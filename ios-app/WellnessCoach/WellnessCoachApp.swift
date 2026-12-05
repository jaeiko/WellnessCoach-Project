import SwiftUI
import WebKit

@main
struct WellnessCoachApp: App {
    var body: some Scene { WindowGroup { MindView() } }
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
    private let api = WellnessAPI()
    private let demo = (Bundle.main.object(forInfoDictionaryKey: "WellnessDemo") as? String) == "YES"
    private var store: [String: Any] = [:]
    private var storeURL: URL!
    private var sharingAllowed: Bool {
        store["consent"] as? Bool == true && (demo || store["consentVersion"] as? String != nil)
    }
    private var pageGeneration = 0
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
            if store["chatSession"] == nil { try write("chatSession", "session_" + UUID().uuidString) }
            return ["date":fmt.string(from:Date()),"chatSession":store["chatSession"] ?? "","consent":sharingAllowed,"demo":demo,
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
            try write("consent", allow)
            if !allow { try write("chatThread", []); try write("chatSession", "session_" + UUID().uuidString) }
        case "chatHealth":
            let enabled = args["enabled"] as? Bool == true
            if enabled && !demo { try await health.authorize(); try write("requestedHealth", true) }
            try write("chatHealth", enabled)
        case "chatToday":
            guard store["chatHealth"] as? Bool == true else { return [:] as [String:Any] }
            let now = Date()
            let record = demo ? DayRecord(steps:4280,sleep:427) : await health.read(now)
            var row: [String:Any] = ["date":fmt.string(from:now)]
            row["steps"] = record.steps; row["sleep"] = record.sleep
            return row
        case "saveChat":
            if sharingAllowed || demo {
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
            do {
                return try await api.post(route, body: payload, demo: demo, demoUID: store["demoUID"] as? String ?? "",
                                          consent: store["consentVersion"] as? String)
            } catch WellnessPolicyError.changed {
                try write("consent", false)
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
