import UIKit
import WebKit

@MainActor
final class LiveCallController: UIViewController, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
    let page: URL
    let ticket: () async throws -> [String:Any]
    let turn: (String,String,Bool) -> Void
    let ended: () -> Void
    private var browser: WKWebView!
    private var closed = false
    private var pending: Task<Void,Never>?
    init(page:URL, ticket:@escaping () async throws->[String:Any], turn:@escaping (String,String,Bool)->Void, ended:@escaping ()->Void) {
        self.page=page;self.ticket=ticket;self.turn=turn;self.ended=ended
        super.init(nibName:nil,bundle:nil)
        modalPresentationStyle = .overFullScreen
    }
    required init?(coder:NSCoder){fatalError()}
    override func viewDidLoad(){
        super.viewDidLoad()
        view.backgroundColor = .systemBackground
        let config=WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.mediaTypesRequiringUserActionForPlayback=[]
        config.allowsInlineMediaPlayback=true
        config.userContentController.add(self,name:"welcoLive")
        browser=WKWebView(frame:.zero,configuration:config);browser.uiDelegate=self;browser.navigationDelegate=self
        let close=UIButton(type:.system);close.setTitle("채팅으로 돌아가기",for:.normal)
        close.addTarget(self,action:#selector(userClose),for:.touchUpInside)
        let stack=UIStackView(arrangedSubviews:[browser,close]);stack.axis = .vertical;stack.spacing=6
        view.addSubview(stack);stack.translatesAutoresizingMaskIntoConstraints=false
        NSLayoutConstraint.activate([stack.leadingAnchor.constraint(equalTo:view.leadingAnchor),stack.trailingAnchor.constraint(equalTo:view.trailingAnchor),
             stack.topAnchor.constraint(equalTo:view.safeAreaLayoutGuide.topAnchor),stack.bottomAnchor.constraint(equalTo:view.safeAreaLayoutGuide.bottomAnchor),close.heightAnchor.constraint(equalToConstant:48)])
        NotificationCenter.default.addObserver(self,selector:#selector(finish),name:UIApplication.didEnterBackgroundNotification,object:nil)
        browser.load(URLRequest(url:page))
    }
    @objc private func userClose(){
        if browser.url==page {browser.evaluateJavaScript("window.endWelcoLive?.()") { [weak self] _,_ in self?.finish() }} else {finish()}
    }
    @objc func finish(){
        guard !closed else{return};closed=true;pending?.cancel()
        NotificationCenter.default.removeObserver(self)
        browser?.configuration.userContentController.removeScriptMessageHandler(forName:"welcoLive")
        browser?.stopLoading();browser?.loadHTMLString("",baseURL:nil)
        dismiss(animated:true);ended()
    }
    func webView(_ webView:WKWebView, decidePolicyFor action:WKNavigationAction, decisionHandler:@escaping (WKNavigationActionPolicy)->Void){
        decisionHandler(action.targetFrame?.isMainFrame==true && action.request.url==page ? .allow:.cancel)
    }
    func webView(_ webView:WKWebView, requestMediaCapturePermissionFor origin:WKSecurityOrigin, initiatedByFrame frame:WKFrameInfo,
                 type:WKMediaCaptureType, decisionHandler:@escaping (WKPermissionDecision)->Void){
        decisionHandler(!closed && frame.isMainFrame && origin.protocol=="https" && origin.host==page.host && webView.url==page && type == .microphone ? .prompt:.deny)
    }
    func userContentController(_ c:WKUserContentController,didReceive msg:WKScriptMessage){
        guard !closed,msg.frameInfo.isMainFrame,msg.frameInfo.request.url==page,let ev=msg.body as? [String:Any] else{return}
        switch ev["type"] as? String {
        case "ticket":
            pending?.cancel()
            pending=Task { [weak self] in
                guard let self else{return}
                let data:[String:Any]
                do {data=try await ticket()}catch{data=["error":"실시간 통화에 연결하지 못했어요. 다시 시도해 주세요."]}
                guard !closed,!Task.isCancelled,browser.url==page else{return}
                browser.callAsyncJavaScript("window.receiveTicket(data)",arguments:["data":data],in:nil,in:.page,completionHandler:nil)
            }
        case "turn": turn(String((ev["user"] as? String ?? "").prefix(4000)),String((ev["coach"] as? String ?? "").prefix(4000)),ev["interrupted"] as? Bool == true)
        case "end": finish()
        default: break
        }
    }
}
