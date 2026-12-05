import SwiftUI
import WebKit
import FirebaseAuth
import FirebaseCore

@main
struct WellnessCoachApp: App {
    var body: some Scene {
        WindowGroup {
            if (Bundle.main.object(forInfoDictionaryKey:"WellnessDemo") as? String) == "YES" { MindView() }
            else { FirstRunView().onOpenURL { url in
                if FirebaseApp.app() != nil { _ = Auth.auth().canHandle(url) }
            } }
        }
    }
}

struct MindView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> MindController { MindController() }
    func updateUIViewController(_ controller: MindController, context: Context) {}
}

@MainActor
final class MindController: UIViewController, WKScriptMessageHandler, WKNavigationDelegate {
    private var web: WKWebView!
    private let health = HealthReader()
    private let speech = SpeechInput()
    private let api = WellnessAPI.shared
    private weak var liveCall: LiveCallController?
    private let demo = (Bundle.main.object(forInfoDictionaryKey: "WellnessDemo") as? String) == "YES"
    private var store: [String: Any] = [:]
    private var storeURL: URL!
    private var sharingAllowed: Bool {
        store["consent"] as? Bool == true && (demo || store["consentVersion"] as? String != nil)
    }
    private var pageGeneration = 0
    private var consentGeneration = 0
    private var erasing = false
    private var storageReady = false
    private var startPage: URL!
    private let fmt: DateFormatter = {
        let date = DateFormatter(); date.locale = Locale(identifier:"en_US_POSIX")
        date.calendar = Calendar(identifier:.gregorian); date.dateFormat = "yyyy-MM-dd"; return date
    }()

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        do {
            let dir = try FileManager.default.url(for:.applicationSupportDirectory, in:.userDomainMask, appropriateFor:nil, create:true)
            var privateDir = dir.appendingPathComponent("Wellness", isDirectory:true)
            try FileManager.default.createDirectory(at:privateDir,withIntermediateDirectories:true,
                                                   attributes:[.protectionKey:FileProtectionType.complete])
            var values = URLResourceValues(); values.isExcludedFromBackup = true; try privateDir.setResourceValues(values)
            storeURL = privateDir.appendingPathComponent("journal.json")
            if FileManager.default.fileExists(atPath:storeURL.path) {
                guard let restored = try JSONSerialization.jsonObject(with:Data(contentsOf:storeURL)) as? [String:Any] else { throw MindError("기록을 읽지 못했어요.") }
                store = restored
            }
            storageReady = true
        } catch { storageReady = false }
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.userContentController.add(MessageProxy(self), name:"wellness")
        web = WKWebView(frame:.zero, configuration:config)
        web.navigationDelegate = self
        view.addSubview(web); web.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([web.leadingAnchor.constraint(equalTo:view.leadingAnchor),web.trailingAnchor.constraint(equalTo:view.trailingAnchor),
                                      web.topAnchor.constraint(equalTo:view.safeAreaLayoutGuide.topAnchor),web.bottomAnchor.constraint(equalTo:view.keyboardLayoutGuide.topAnchor)])
        startPage = Bundle.main.url(forResource:"index",withExtension:"html",subdirectory:"mobile-ui")
        if let url = startPage { web.loadFileURL(url,allowingReadAccessTo:url.deletingLastPathComponent()) }
        NotificationCenter.default.addObserver(self, selector:#selector(background), name:UIApplication.didEnterBackgroundNotification, object:nil)
    }
    @objc private func background() {
        speech.stop(cancel:true); speech.silence()
        web.evaluateJavaScript("window.endChatCall?.()")
    }
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy)->Void) {
        decisionHandler(action.request.url?.standardizedFileURL == startPage?.standardizedFileURL && action.targetFrame?.isMainFrame == true ? .allow : .cancel)
    }
    private func write(_ key:String, _ value:Any) throws {
        guard storageReady else { throw MindError("잠금 해제 후 앱을 다시 열어주세요.") }
        var updated = store; updated[key] = value
        try JSONSerialization.data(withJSONObject:updated).write(to:storeURL,options:[.atomic,.completeFileProtection])
        store = updated
    }

    private func forgetChat() throws -> String {
        let next = "session_" + UUID().uuidString
        var updated = store
        updated["chatSession"] = next
        updated["chatThread"] = []
        updated["consent"] = false
        consentGeneration += 1
        liveCall?.finish()
        speech.stop(cancel: true)
        speech.silence()
        let data = try JSONSerialization.data(withJSONObject: updated)
        try data.write(to: storeURL, options: [.atomic, .completeFileProtection])
        store = updated
        return next
    }

    func userContentController(_ controller: WKUserContentController, didReceive message: WKScriptMessage) {
        guard message.frameInfo.isMainFrame, message.frameInfo.request.url?.standardizedFileURL == startPage.standardizedFileURL,
              let msg = message.body as? [String:Any], let id = msg["id"] as? Int,
              let action = msg["action"] as? String, let args = msg["data"] as? [String:Any] else { return }
        let generation = pageGeneration
        Task {
            do {
                let result = try await handle(action, args)
                if generation == pageGeneration { reply(id, result, NSNull()) }
            } catch {
                if generation == pageGeneration {
                    reply(id, NSNull(), (error as? MindError)?.message ?? "요청을 완료하지 못했어요. 연결과 권한을 확인해주세요.")
                }
            }
        }
    }
    private func reply(_ id:Int,_ value:Any,_ error:Any) {
        web.callAsyncJavaScript("window.wellnessReply(id,value,error)",arguments:["id":id,"value":value,"error":error],in:nil,in:.page,completionHandler:nil)
    }
    private func handle(_ action:String,_ args:[String:Any]) async throws -> Any {
        guard !erasing else { throw MindError("계정 삭제를 처리하고 있어요.") }
        let entries = store["entries"] as? [String:[String:Any]] ?? [:]
        switch action {
        case "bootstrap":
            guard storageReady else { throw MindError("저장된 일기를 열 수 없어요. 기기를 잠금 해제한 뒤 다시 실행해주세요.") }
            if !demo, store["setupReadApplied"] == nil, UserDefaults.standard.object(forKey:"wellco.setup.read") != nil {
                let read=UserDefaults.standard.bool(forKey:"wellco.setup.read")
                try write("chatHealth",read)
                if read { try write("requestedHealth",true) }
                try write("setupReadApplied",true)
            }
            if store["chatSession"] == nil { try write("chatSession", "session_" + UUID().uuidString) }
            guard let rulesURL = Bundle.main.url(forResource: "chat-commands", withExtension: "tsv", subdirectory: "mobile-ui") else {
                throw MindError("대화 기능을 열지 못했어요.")
            }
            let commandRules = try String(contentsOf: rulesURL, encoding: .utf8)
            let style = try String(contentsOf: rulesURL.deletingLastPathComponent().appendingPathComponent("coach-voice.txt"), encoding: .utf8)
            let guideData = try Data(contentsOf: rulesURL.deletingLastPathComponent().appendingPathComponent("health-guides.json"))
            let guides = try JSONSerialization.jsonObject(with: guideData) as? [[String:Any]] ?? []
            return ["pocket":store["pocket"] ?? [:], "guideCards":guides, "practiceLog":store["practiceLog"] ?? [], "coachStyle": style.trimmingCharacters(in: .whitespacesAndNewlines), "commandRules": commandRules, "tasks": store["tasks"] ?? [], "date":fmt.string(from:Date()),"chatSession":store["chatSession"] ?? "","consent":sharingAllowed,"demo":demo,
                    "entries":entries,"habits":store["habits"] ?? [],"chatHome":true,
                    "chatHealth":store["chatHealth"] ?? false,"chatThread":store["chatThread"] ?? []] as [String:Any]
        case "eraseAccount":
            guard storageReady else { throw MindError("기기를 잠금 해제한 뒤 다시 시도해주세요.") }
            erasing = true
            defer { erasing = false }
            speech.stop(cancel: true)
            speech.silence()
            try await api.eraseAccount(demo: demo, demoUID: store["demoUID"] as? String)
            try JSONSerialization.data(withJSONObject: [String: Any]()).write(to: storeURL, options: [.atomic, .completeFileProtection])
            store = [:]
            UserDefaults.standard.removeObject(forKey:"wellco.setup.uid")
            UserDefaults.standard.removeObject(forKey:"wellco.setup.read")
            NotificationCenter.default.post(name:.init("WelcoAccountErased"),object:nil)
            pageGeneration += 1
            web.loadFileURL(startPage, allowingReadAccessTo: startPage.deletingLastPathComponent())
        case "disclosure":
            return try await api.disclosure(demo: demo)
        case "consent":
            let allow = args["allow"] as? Bool ?? false
            if allow && !demo {
                guard let version = args["version"] as? String, !version.isEmpty else { throw MindError("데이터 처리 안내를 확인해주세요.") }
                try write("consentVersion", version)
            }
            if !allow { return ["session": try forgetChat()] }
            try write("consent", true)
        case "pocket":
            guard let data=args["state"] as? [String:Any], try JSONSerialization.data(withJSONObject:data).count <= 2_000_000 else { throw MindError("기록을 저장할 수 없어요.") }
            try write("pocket",data)
        case "liveOpen":
            guard sharingAllowed, !demo, liveCall==nil, let base=Bundle.main.object(forInfoDictionaryKey:"WellnessAPIURL") as? String,
                  let page=URL(string:base)?.appendingPathComponent("live-call/index.html"),page.scheme=="https" else {throw MindError("실시간 통화는 연결된 운영 버전에서 사용할 수 있어요.")}
            let vc=LiveCallController(page:page,ticket:{ [weak self] in
                guard let self,self.sharingAllowed else{throw MindError("전송이 꺼져 있어요.")}
                let input=try await self.web.callAsyncJavaScript("return await window.welcoVoicePayload()",arguments:[:],in:nil,contentWorld:.page)
                guard let payload=input as? [String:Any], let reply=try await self.handle("api",["route":"voice/session","payload":payload]) as? [String:Any] else{throw MindError("통화를 준비하지 못했어요.")}
                return reply
            },turn:{ [weak self] u,c,i in
                guard let self,self.sharingAllowed else{return}
                self.web.callAsyncJavaScript("return await window.welcoVoiceTurn(u,c,i)",arguments:["u":u,"c":c,"i":i],in:nil,in:.page,completionHandler:nil)
            },ended:{ [weak self] in
                self?.liveCall=nil;self?.web.evaluateJavaScript("window.welcoVoiceEnded?.()")
            })
            liveCall=vc;present(vc,animated:true)
        case "liveClose": liveCall?.finish()
        case "practiceLog":
            guard let items = args["items"] as? [[String:String]], items.count <= 14,
                  items.allSatisfy({ ["active","held","done"].contains($0["status"] ?? "") && ($0["title"]?.count ?? 0) <= 120 }) else {
                throw MindError("건강 실천을 저장하지 못했어요.")
            }
            try write("practiceLog", items)
        case "emergencyDial":
            guard let number = URL(string: "tel:119"), await UIApplication.shared.open(number) else {
                throw MindError("휴대폰의 전화 앱에서 119를 눌러 주세요.")
            }
        case "shareText":
            guard let text = args["text"] as? String, !text.isEmpty, presentedViewController == nil else { throw MindError("공유 창을 열지 못했어요.") }
            let sheet = UIActivityViewController(activityItems: [text], applicationActivities: nil)
            sheet.popoverPresentationController?.sourceView = view
            sheet.popoverPresentationController?.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
            present(sheet, animated: true)
        case "chatHealth":
            let enabled = args["enabled"] as? Bool == true
            if enabled && !demo { try await health.authorize(); try write("requestedHealth", true) }
            try write("chatHealth", enabled)
        case "chatToday":
            guard store["chatHealth"] as? Bool == true else { return [:] as [String:Any] }
            let requested = args["date"] as? String ?? fmt.string(from: Date())
            guard let day = fmt.date(from: requested), fmt.string(from: day) == requested, requested <= fmt.string(from: Date()) else {
                throw MindError("조회할 날짜를 확인해 주세요.")
            }
            let record = demo ? DayRecord(steps:4280,sleep:427) : await health.read(day)
            var row: [String:Any] = ["date":requested]
            row["steps"] = record.steps; row["sleep"] = record.sleep
            return row
        case "saveChat":
            if sharingAllowed, let requested = args["session"] as? String, requested == store["chatSession"] as? String {
                let items = args["items"] as? [[String:Any]] ?? []
                try write("chatThread", Array(items.suffix(40)))
            }
        case "saveDay":
            guard let day = args["date"] as? String, fmt.date(from:day) != nil else { throw MindError("날짜를 확인해주세요.") }
            var updated = entries;updated[day] = args["entry"] as? [String:Any];try write("entries",updated)
        case "habits": try write("habits",args["items"] ?? [])
        case "health":
            if !demo { try await health.authorize();try write("requestedHealth",true) }
        case "week":
            guard let day = args["end"] as? String, let end = fmt.date(from:day) else { throw MindError("날짜를 확인해주세요.") }
            var rows:[[String:Any]] = []
            for i in (0...6).reversed() {
                let d = Calendar.current.date(byAdding:.day,value:-i,to:end)!
                let key = fmt.string(from:d)
                var record = DayRecord()
                if demo { record = DayRecord(steps:4280+Calendar.current.component(.day,from:d)*37,sleep:427) }
                else if store["requestedHealth"] as? Bool == true { record = await health.read(d) }
                var row:[String:Any] = ["date":key,"energy":entries[key]?["energy"] ?? ""]
                row["steps"] = record.steps;row["sleep"] = record.sleep;rows.append(row)
            }
            return rows
        case "api":
            guard sharingAllowed, let route = args["route"] as? String, let payload = args["payload"] as? [String:Any] else { throw MindError("서버 전송 동의가 필요해요.") }
            if demo && store["demoUID"] == nil { try write("demoUID", "demo_" + UUID().uuidString) }
            let consentAtStart = consentGeneration
            do {
                let response = try await api.post(route, body: payload, demo: demo, demoUID: store["demoUID"] as? String ?? "",
                                          consent: store["consentVersion"] as? String)
                guard consentAtStart == consentGeneration, sharingAllowed else { throw MindError("전송 동의가 변경됐어요.") }
                return response
            } catch WellnessPolicyError.changed {
                if consentAtStart == consentGeneration {
                    let next = try forgetChat()
                    web.callAsyncJavaScript("window.resetSharing?.(next)", arguments: ["next": next], in: nil, in: .page, completionHandler: nil)
                }
                throw MindError("AI 제공자 안내가 바뀌었어요. 서버 전송에 다시 동의해주세요.")
            }
        case "record": return ["text":try await speech.listen(automaticEnd: args["conversation"] as? Bool == true)]
        case "speakTurn": try await speech.speakAndWait(args["text"] as? String ?? "")
        case "stopRecord": speech.stop(cancel:args["cancel"] as? Bool ?? false)
        case "speak": speech.speak(args["text"] as? String ?? "")
        case "silence": speech.silence()
        case "open":
            guard let raw = args["url"] as? String, let url = URL(string:raw), url.scheme == "https", url.host != nil,
                  await UIApplication.shared.open(url) else { throw MindError("링크를 열지 못했어요. 다시 시도해 주세요.") }
        default: throw MindError("지원하지 않는 동작이에요.")
        }
        return NSNull()
    }
}

private final class MessageProxy: NSObject, WKScriptMessageHandler {
    weak var controller: MindController?
    init(_ controller:MindController) { self.controller = controller }
    func userContentController(_ userContentController: WKUserContentController,didReceive message: WKScriptMessage) {
        controller?.userContentController(userContentController,didReceive:message)
    }
}
