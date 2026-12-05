import SwiftUI
import FirebaseAuth
import FirebaseCore

@MainActor
struct FirstRunView: View {
    @State private var loaded = false
    @State private var uid: String?
    @State private var done = false
    @State private var number = ""
    @State private var code = ""
    @State private var verification: String?
    @State private var resendAfter = Date.distantPast
    @State private var busy = false
    @State private var message = ""

    private var normalized: String? {
        let stripped = number.components(separatedBy: CharacterSet(charactersIn:" ()-")).joined()
        let candidate = stripped.hasPrefix("010") ? "+82"+String(stripped.dropFirst()) : stripped
        let pattern = candidate.hasPrefix("+82") ? #"^\+8210[0-9]{8}$"# : #"^\+[1-9][0-9]{7,14}$"#
        return candidate.range(of:pattern,options:.regularExpression) != nil ? candidate : nil
    }
    private func loadIdentity() async {
        do {
            uid = try await WellnessAPI.shared.verifiedPhoneUID()
            done = uid != nil && uid == UserDefaults.standard.string(forKey:"wellco.setup.uid")
            loaded = true
        } catch { loaded = false; message = error.localizedDescription }
    }
    private func configure() throws {
        if FirebaseApp.app() != nil { return }
        guard let id = Bundle.main.object(forInfoDictionaryKey:"FirebasePhoneAppID") as? String,
              id.range(of:#"^1:[0-9]+:ios:[0-9a-fA-F]+$"#,options:.regularExpression) != nil,
              let key=Bundle.main.object(forInfoDictionaryKey:"FirebaseAPIKey") as? String else {
            throw MindError("지금은 아이폰 문자 인증을 열 수 없어요. 앱 설정을 확인해 주세요.")
        }
        let options = FirebaseOptions(googleAppID:id,gcmSenderID:String(id.split(separator:":")[1]))
        options.apiKey = key
        options.projectID = "wellnesscoach-agentic-ai"
        options.bundleID = Bundle.main.bundleIdentifier ?? "com.wellnesscoach.mobile"
        let scheme = "app-"+id.replacingOccurrences(of:":",with:"-")
        let registered=(Bundle.main.object(forInfoDictionaryKey:"CFBundleURLTypes") as? [[String:Any]] ?? []).compactMap{$0["CFBundleURLSchemes"] as? [String]}.flatMap{$0}
        guard registered.contains(scheme) else { throw MindError("아이폰 인증을 마치려면 앱 설정을 확인해야 해요.") }
        FirebaseApp.configure(options:options)
        Auth.auth().languageCode = "ko"
    }
    private func send() async {
        guard !busy, let phone=normalized else { return }
        busy = true; message = ""; defer {busy=false}
        do {
            try configure()
            verification = try await PhoneAuthProvider.provider().verifyPhoneNumber(phone,uiDelegate:nil)
            code = ""; resendAfter = Date().addingTimeInterval(60)
        } catch { message=(error as? MindError)?.message ?? "문자를 보내지 못했어요. 번호와 연결을 확인한 뒤 다시 시도해 주세요." }
    }
    private func confirm() async {
        guard !busy,let id=verification else{return}
        busy=true;message="";defer{busy=false}
        do {uid=try await WellnessAPI.shared.confirmPhone(id,code:code);verification=nil;code="";number=""}
        catch{message=(error as? MindError)?.message ?? "인증을 마치지 못했어요. 다시 시도해 주세요."}
    }
    private func chooseHealthAccess() async {
        guard let uid,!busy else{return}
        busy=true;message="";defer{busy=false}
        do { try await HealthReader().authorize() }
        catch { message="Apple 건강을 열지 못했어요. 설정을 확인하고 다시 시도해 주세요.";return }
        UserDefaults.standard.set(true,forKey:"wellco.setup.read")
        UserDefaults.standard.set(uid,forKey:"wellco.setup.uid")
        done=true
    }
    var body: some View {
        Group {
            if done { MindView() }
            else if !loaded {
                VStack(spacing:16) {ProgressView(); if !message.isEmpty {Text(message);Button("다시 확인"){Task{await loadIdentity()}}}}
            } else {
                ScrollView { VStack(alignment:.leading,spacing:16) {
                    Text("웰시코기").font(.headline).foregroundStyle(.secondary)
                    Text(uid == nil ? "휴대폰 번호로 시작해요" : "Apple 건강을 연결할까요?").font(.title.bold())
                    if uid == nil {
                        Text("인증 문자를 받으면 같은 번호로 다시 로그인할 수 있어요. Google Firebase가 인증과 부정 사용 방지를 위해 번호를 처리해요.")
                        TextField("휴대폰 번호",text:$number).keyboardType(.phonePad).textContentType(.telephoneNumber).textFieldStyle(.roundedBorder).disabled(verification != nil || busy)
                        if verification == nil {
                            Button("인증 문자 받기"){Task{await send()}}.buttonStyle(.borderedProminent).disabled(busy || normalized==nil)
                        } else {
                            TextField("문자로 받은 6자리",text:$code).keyboardType(.numberPad).textContentType(.oneTimeCode).textFieldStyle(.roundedBorder)
                            Button("번호 확인"){Task{await confirm()}}.buttonStyle(.borderedProminent).disabled(busy || code.range(of:#"^[0-9]{6}$"#,options:.regularExpression)==nil)
                            TimelineView(.periodic(from:.now,by:1)){time in
                                let left=max(0,Int(ceil(resendAfter.timeIntervalSince(time.date))))
                                Button(left>0 ? "문자 다시 받기 (\(left)초)" : "문자 다시 받기"){Task{await send()}}.disabled(busy || left>0)
                            }
                            Button("번호 바꾸기"){verification=nil;code="";message=""}.disabled(busy)
                        }
                    } else {
                        Text("걸음과 수면 중 함께 볼 항목을 고르세요. Apple Watch가 없어도 iPhone에 기록된 값이 있으면 볼 수 있어요.")
                        Text("권한 선택을 마치면 채팅이 열려요. 읽을 수 있는 기록만 코칭에 쓰고, 서버 전송은 따로 선택해요.")
                        Button("Apple 건강에서 항목 선택"){Task{await chooseHealthAccess()}}.buttonStyle(.borderedProminent).disabled(busy)
                    }
                    if busy{ProgressView()}
                    if !message.isEmpty{Text(message).foregroundStyle(.red).accessibilityLabel(message)}
                }.frame(maxWidth:460,alignment:.leading).padding(26).frame(maxWidth:.infinity) }
            }
        }.task {await loadIdentity()}
         .onReceive(NotificationCenter.default.publisher(for:.init("WelcoAccountErased"))){_ in
             done=false;uid=nil;verification=nil;code="";number="";message="";loaded=true
         }
    }
}
