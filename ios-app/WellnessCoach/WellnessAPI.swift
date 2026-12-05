import Foundation
import Security

struct MindError: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}

enum WellnessPolicyError: Error { case changed }
private enum FirebaseIdentityError: Error { case deleted }

actor WellnessAPI {
    static let shared = WellnessAPI()
    private let service = "WellnessCoach.Firebase"
    private var identityTask: Task<(String, String), Error>?
    private var identity: (user: String, token: String, expiry: Date)?
    private let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 60
        config.urlCache = nil
        return URLSession(configuration: config)
    }()
    private func credential(_ key: String) async throws -> (String, String) {
        if let identity, identity.expiry > Date() { return (identity.user, identity.token) }
        if let identityTask { return try await identityTask.value }
        let task = Task { try await exchange(key) }
        identityTask = task
        defer { identityTask = nil }
        return try await task.value
    }
    private func keychainQuery(_ key: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: key]
    }

    private func storedData(_ key: String) throws -> Data? {
        var item: CFTypeRef?
        let query = keychainQuery(key).merging([kSecReturnData as String:true]) { _, value in value }
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = item as? Data else { throw MindError("기기를 잠금 해제한 뒤 다시 열어 주세요.") }
        return data
    }

    private func storeData(_ value: String, key: String) throws {
        let query = keychainQuery(key)
        let attrs: [String:Any] = [kSecValueData as String:Data(value.utf8), kSecAttrAccessible as String:kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        let status = SecItemUpdate(query as CFDictionary, attrs as CFDictionary)
        if status == errSecItemNotFound {
            guard SecItemAdd(query.merging(attrs){_,v in v} as CFDictionary,nil) == errSecSuccess else { throw MindError("로그인을 저장하지 못했어요.") }
        } else if status != errSecSuccess { throw MindError("로그인을 저장하지 못했어요.") }
    }

    private var appKey: String { Bundle.main.object(forInfoDictionaryKey:"FirebaseAPIKey") as? String ?? "" }

    func verifiedPhoneUID() throws -> String? {
        guard try storedData(appKey) != nil, let saved = try storedData(appKey + ".phone") else { return nil }
        return String(data:saved,encoding:.utf8)
    }

    func confirmPhone(_ verification: String, code: String) async throws -> String {
        guard !appKey.isEmpty, code.range(of:"^[0-9]{6}$",options:.regularExpression) != nil else { throw MindError("문자로 받은 숫자 6자리를 확인해 주세요.") }
        if let pending = identityTask { _ = try await pending.value }
        var previousUID: String?
        var body = ["sessionInfo":verification,"code":code]
        if try storedData(appKey) != nil {
            let (uid,token) = try await credential(appKey)
            previousUID = uid; body["idToken"] = token
        }
        var url = URLComponents(string:"https://identitytoolkit.googleapis.com/v1/accounts:signInWithPhoneNumber")!
        url.queryItems = [URLQueryItem(name:"key",value:appKey)]
        var req = URLRequest(url:url.url!)
        req.httpMethod = "POST"
        req.setValue("application/json",forHTTPHeaderField:"Content-Type")
        req.setValue(Bundle.main.bundleIdentifier,forHTTPHeaderField:"X-Ios-Bundle-Identifier")
        req.httpBody = try JSONSerialization.data(withJSONObject:body)
        let (data,response) = try await session.data(for:req)
        let reply = try JSONSerialization.jsonObject(with:data) as? [String:Any]
        if reply?["temporaryProof"] != nil || (reply?["error"] as? [String:Any])?["message"] as? String == "PHONE_NUMBER_EXISTS" {
            throw MindError("이미 다른 계정에 연결한 번호예요. 이 기기의 기록은 그대로 있어요.")
        }
        guard (response as? HTTPURLResponse)?.statusCode == 200, let uid=reply?["localId"] as? String,
              let token=reply?["idToken"] as? String, let refresh=reply?["refreshToken"] as? String,
              previousUID==nil || previousUID==uid else { throw MindError("인증번호와 유효 시간을 확인하고 다시 시도해 주세요.") }
        try storeData(refresh,key:appKey)
        identity=(uid,token,Date().addingTimeInterval(3300))
        try storeData(uid,key:appKey+".phone")
        return uid
    }

    private func exchange(_ key: String) async throws -> (String, String) {
        let query = keychainQuery(key)
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query.merging([kSecReturnData as String:true]) { _, new in new } as CFDictionary, &item)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw MindError("로그인 정보를 읽지 못했어요.") }
        let refresh = (item as? Data).flatMap { String(data: $0, encoding: .utf8) }
        var url = URLComponents(string: refresh == nil ? "https://identitytoolkit.googleapis.com/v1/accounts:signUp" : "https://securetoken.googleapis.com/v1/token")!
        url.queryItems = [URLQueryItem(name: "key", value: key)]
        var req = URLRequest(url: url.url!)
        req.httpMethod = "POST"
        req.setValue(Bundle.main.bundleIdentifier, forHTTPHeaderField: "X-Ios-Bundle-Identifier")
        if let refresh {
            var form = URLComponents()
            form.queryItems = [URLQueryItem(name:"grant_type",value:"refresh_token"),URLQueryItem(name:"refresh_token",value:refresh)]
            req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField:"Content-Type")
            req.httpBody = form.percentEncodedQuery?.replacingOccurrences(of:"+",with:"%2B").data(using:.utf8)
        } else {
            req.setValue("application/json",forHTTPHeaderField:"Content-Type")
            req.httpBody = Data("{\"returnSecureToken\":true}".utf8)
        }
        let (data,response) = try await session.data(for:req)
        if refresh != nil, let errorBody = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
           let error = errorBody["error"] as? [String: Any], error["message"] as? String == "USER_NOT_FOUND" {
            throw FirebaseIdentityError.deleted
        }
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let json = try JSONSerialization.jsonObject(with:data) as? [String:Any],
              let uid = (json["localId"] ?? json["user_id"]) as? String,
              let token = (json["idToken"] ?? json["id_token"]) as? String,
              let next = (json["refreshToken"] ?? json["refresh_token"]) as? String else { throw MindError("Firebase 로그인을 확인해주세요.") }
        let attrs: [String:Any] = [kSecValueData as String:Data(next.utf8),kSecAttrAccessible as String:kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
        let write = status == errSecItemNotFound ? SecItemAdd(query.merging(attrs){_,v in v} as CFDictionary,nil) :
            SecItemUpdate(query as CFDictionary,attrs as CFDictionary)
        guard write == errSecSuccess else { throw MindError("로그인 정보를 저장하지 못했어요.") }
        identity = (uid,token,Date().addingTimeInterval(3300));return (uid,token)
    }
    func eraseAccount(demo: Bool, demoUID: String?) async throws {
        if demo {
            if let demoUID {
                _ = try await send("account/delete", body: ["userId": demoUID], token: nil, demo: true)
            }
            return
        }
        if let task = identityTask { _ = try await task.value }
        let key = Bundle.main.object(forInfoDictionaryKey: "FirebaseAPIKey") as? String ?? ""
        let query = keychainQuery(key)
        let status = SecItemCopyMatching(query as CFDictionary, nil)
        if status == errSecItemNotFound && identity == nil { return }
        guard status == errSecSuccess else { throw MindError("로그인 정보를 확인해주세요.") }
        do {
            let (uid, token) = try await credential(key)
            let reply = try await send("account/delete", body: ["userId": uid], token: token, demo: false)
            guard reply["deleted"] as? Bool == true else { throw MindError("계정 삭제를 다시 시도해주세요.") }
        } catch FirebaseIdentityError.deleted {
            // The server deletes Auth last. A previous response can be lost after that point.
        }
        let result = SecItemDelete(query as CFDictionary)
        guard result == errSecSuccess || result == errSecItemNotFound else { throw MindError("로그인 정보를 지우지 못했어요.") }
        SecItemDelete(keychainQuery(key+".phone") as CFDictionary)
        identity = nil
    }

    func post(_ route: String, body: [String: Any], demo: Bool, demoUID: String, consent: String?) async throws -> [String: Any] {
        guard ["reflection", "appointments", "chat", "voice/session", "meals/analyze"].contains(route) else { throw MindError("요청을 확인해주세요.") }
        var data = body
        if demo {
            data["userId"] = demoUID
            return try await send(route, body: data, token: nil, demo: true)
        }
        guard let key = Bundle.main.object(forInfoDictionaryKey: "FirebaseAPIKey") as? String, !key.isEmpty else {
            throw MindError("Firebase API 설정이 필요해요.")
        }
        guard let verified = try verifiedPhoneUID(), UserDefaults.standard.string(forKey:"wellco.setup.uid") == verified else {
            throw MindError("휴대폰 인증과 건강 앱 연결을 먼저 마쳐 주세요.")
        }
        let (uid, token) = try await credential(key)
        guard uid == verified else { throw MindError("휴대폰 번호를 다시 인증해 주세요.") }
        data["userId"] = uid
        return try await send(route, body: data, token: token, demo: false, consent: consent)
    }

    private func endpoint(_ route: String, demo: Bool) throws -> URL {
        guard let raw = Bundle.main.object(forInfoDictionaryKey: "WellnessAPIURL") as? String,
              let base = URL(string: raw), base.host != nil,
              base.scheme == "https" || (demo && base.scheme == "http" && ["localhost","127.0.0.1"].contains(base.host ?? "")) else {
            throw MindError("코치 서버 주소를 확인해주세요.")
        }
        return base.appendingPathComponent(route)
    }

    func disclosure(demo: Bool) async throws -> [String: Any] {
        let (data, response) = try await session.data(from: endpoint("privacy", demo: demo))
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let info = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw MindError("데이터 처리 안내를 열지 못했어요.")
        }
        return info
    }

    private func send(_ route: String, body: [String: Any], token: String?, demo: Bool, consent: String? = nil) async throws -> [String: Any] {
        var request = URLRequest(url: try endpoint(route, demo: demo))
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if let consent { request.setValue(consent, forHTTPHeaderField: "X-Wellness-Consent") }
        if let token { request.setValue("Bearer " + token, forHTTPHeaderField: "Authorization") }
        request.httpBody = try JSONSerialization.data(withJSONObject: body)
        let (bytes, response) = try await session.data(for: request)
        if (response as? HTTPURLResponse)?.statusCode == 428 { throw WellnessPolicyError.changed }
        guard let obj = try JSONSerialization.jsonObject(with: bytes) as? [String: Any] else {
            throw MindError("서버 응답을 읽지 못했어요.")
        }
        guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else {
            throw MindError(obj["detail"] as? String ?? "요청에 실패했어요.")
        }
        return obj
    }
}
