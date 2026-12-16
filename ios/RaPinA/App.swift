import UIKit
import WebKit
import CoreLocation

// RaPiñA para iPhone/iPad: contenedor nativo de la app web incluida en la carpeta www.
// Ofrece a la página las mismas funciones nativas que el APK de Android (window.Android):
// guardar archivos, imprimir, compartir, consultar fuentes sin CORS (METAR) y GPS.

@main
final class AppDelegate: UIResponder, UIApplicationDelegate {
    var window: UIWindow?

    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
        window = UIWindow(frame: UIScreen.main.bounds)
        window?.rootViewController = WebVC()
        window?.makeKeyAndVisible()
        return true
    }
}

final class WebVC: UIViewController, WKScriptMessageHandler, WKNavigationDelegate, WKUIDelegate, CLLocationManagerDelegate {
    private var web: WKWebView!
    private let loc = CLLocationManager()
    private var geoIds: [String] = []
    private static let allowedHosts: Set<String> = ["aviationweather.gov", "tgftp.nws.noaa.gov", "api.met.no"]

    private static let shim = """
    (function(){
      var post=function(o){window.webkit.messageHandlers.native.postMessage(o)};
      window.Android={
        save:function(n,m,t){post({cmd:'save',n:n,m:m,t:t})},
        print:function(){post({cmd:'print'})},
        share:function(t){post({cmd:'share',t:t})},
        httpGet:function(id,u){post({cmd:'http',id:id,u:u})}
      };
      window.__ios=true;
      var G={},n=0;
      window.__geo=function(id,la,lo,acc){var g=G[id];if(g){delete G[id];g.ok({coords:{latitude:la,longitude:lo,accuracy:acc},timestamp:Date.now()})}};
      window.__geoErr=function(id,msg){var g=G[id];if(g){delete G[id];if(g.err)g.err({code:1,message:msg})}};
      var geo={getCurrentPosition:function(ok,err){var id='g'+(++n);G[id]={ok:ok,err:err};post({cmd:'geo',id:id})},
               watchPosition:function(ok,err){geo.getCurrentPosition(ok,err);return 0},clearWatch:function(){}};
      try{Object.defineProperty(navigator,'geolocation',{value:geo,configurable:true})}catch(e){}
    })();
    """

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .black

        let uc = WKUserContentController()
        uc.add(self, name: "native")
        uc.addUserScript(WKUserScript(source: Self.shim, injectionTime: .atDocumentStart, forMainFrameOnly: true))
        let cfg = WKWebViewConfiguration()
        cfg.userContentController = uc
        cfg.websiteDataStore = .default()

        web = WKWebView(frame: .zero, configuration: cfg)
        web.navigationDelegate = self
        web.uiDelegate = self
        web.isOpaque = false
        web.backgroundColor = .black
        web.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(web)
        NSLayoutConstraint.activate([
            web.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            web.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            web.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            web.trailingAnchor.constraint(equalTo: view.trailingAnchor)
        ])

        loc.delegate = self
        if let url = Bundle.main.url(forResource: "index", withExtension: "html", subdirectory: "www") {
            web.loadFileURL(url, allowingReadAccessTo: url.deletingLastPathComponent())
        }
    }

    override var preferredStatusBarStyle: UIStatusBarStyle { .lightContent }

    // MARK: Utilidades
    private static func js(_ s: String?) -> String {
        guard let s = s, let d = try? JSONSerialization.data(withJSONObject: [s]),
              let a = String(data: d, encoding: .utf8) else { return "null" }
        return String(a.dropFirst().dropLast())
    }

    private func run(_ script: String) {
        DispatchQueue.main.async { self.web.evaluateJavaScript(script, completionHandler: nil) }
    }

    private func present(items: [Any]) {
        let vc = UIActivityViewController(activityItems: items, applicationActivities: nil)
        if let p = vc.popoverPresentationController {
            p.sourceView = view
            p.sourceRect = CGRect(x: view.bounds.midX, y: view.bounds.midY, width: 1, height: 1)
        }
        present(vc, animated: true)
    }

    // MARK: Mensajes desde la página
    func userContentController(_ uc: WKUserContentController, didReceive m: WKScriptMessage) {
        guard let b = m.body as? [String: Any], let cmd = b["cmd"] as? String else { return }
        switch cmd {
        case "http": http(id: b["id"] as? String ?? "", url: b["u"] as? String ?? "")
        case "share": present(items: [b["t"] as? String ?? ""])
        case "save": save(name: b["n"] as? String ?? "archivo.txt", text: b["t"] as? String ?? "")
        case "print": printPage()
        case "geo": geoIds.append(b["id"] as? String ?? ""); requestGeo()
        default: break
        }
    }

    private func http(id: String, url: String) {
        guard let u = URL(string: url), u.scheme == "https", let h = u.host, Self.allowedHosts.contains(h) else {
            run("window.__nat&&window.__nat(\(Self.js(id)),0,null)"); return
        }
        var req = URLRequest(url: u, timeoutInterval: 20)
        req.setValue("RaPinA/1.0 (app de planificacion RPA)", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { data, resp, _ in
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let body = data.flatMap { String(data: $0, encoding: .utf8) }
            self.run("window.__nat&&window.__nat(\(Self.js(id)),\(code),\(Self.js(body)))")
        }.resume()
    }

    private func save(name: String, text: String) {
        let safe = name.replacingOccurrences(of: "/", with: "-")
        let f = FileManager.default.temporaryDirectory.appendingPathComponent(safe)
        do {
            try text.data(using: .utf8)?.write(to: f, options: .atomic)
            present(items: [f])
        } catch {
            present(items: [text])
        }
    }

    private func printPage() {
        let pc = UIPrintInteractionController.shared
        let info = UIPrintInfo(dictionary: nil)
        info.jobName = "RaPiñA - bitácora"
        info.outputType = .general
        pc.printInfo = info
        pc.printFormatter = web.viewPrintFormatter()
        pc.present(animated: true, completionHandler: nil)
    }

    // MARK: GPS
    private func requestGeo() {
        switch loc.authorizationStatus {
        case .notDetermined: loc.requestWhenInUseAuthorization()
        case .denied, .restricted: geoFail("Permiso de ubicación denegado")
        default:
            loc.desiredAccuracy = kCLLocationAccuracyBest
            loc.requestLocation()
        }
    }

    func locationManagerDidChangeAuthorization(_ m: CLLocationManager) {
        if !geoIds.isEmpty { requestGeo() }
    }

    func locationManager(_ m: CLLocationManager, didUpdateLocations l: [CLLocation]) {
        guard let p = l.last else { return }
        let ids = geoIds; geoIds = []
        for id in ids {
            run("window.__geo&&window.__geo(\(Self.js(id)),\(p.coordinate.latitude),\(p.coordinate.longitude),\(p.horizontalAccuracy))")
        }
    }

    func locationManager(_ m: CLLocationManager, didFailWithError e: Error) { geoFail(e.localizedDescription) }

    private func geoFail(_ msg: String) {
        let ids = geoIds; geoIds = []
        for id in ids { run("window.__geoErr&&window.__geoErr(\(Self.js(id)),\(Self.js(msg)))") }
    }

    // MARK: Enlaces externos y diálogos
    func webView(_ w: WKWebView, decidePolicyFor a: WKNavigationAction,
                 decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
        if let u = a.request.url, let s = u.scheme, s == "http" || s == "https", a.navigationType == .linkActivated {
            UIApplication.shared.open(u)
            decisionHandler(.cancel); return
        }
        decisionHandler(.allow)
    }

    func webView(_ w: WKWebView, createWebViewWith c: WKWebViewConfiguration, for a: WKNavigationAction,
                 windowFeatures f: WKWindowFeatures) -> WKWebView? {
        if let u = a.request.url { UIApplication.shared.open(u) }
        return nil
    }

    func webView(_ w: WKWebView, runJavaScriptAlertPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo,
                 completionHandler: @escaping () -> Void) {
        let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "OK", style: .default) { _ in completionHandler() })
        present(a, animated: true)
    }

    func webView(_ w: WKWebView, runJavaScriptConfirmPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo,
                 completionHandler: @escaping (Bool) -> Void) {
        let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "Cancelar", style: .cancel) { _ in completionHandler(false) })
        a.addAction(UIAlertAction(title: "Aceptar", style: .default) { _ in completionHandler(true) })
        present(a, animated: true)
    }

    func webView(_ w: WKWebView, runJavaScriptTextInputPanelWithPrompt p: String, defaultText d: String?,
                 initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        let a = UIAlertController(title: nil, message: p, preferredStyle: .alert)
        a.addTextField { $0.text = d }
        a.addAction(UIAlertAction(title: "Cancelar", style: .cancel) { _ in completionHandler(nil) })
        a.addAction(UIAlertAction(title: "Aceptar", style: .default) { _ in completionHandler(a.textFields?.first?.text) })
        present(a, animated: true)
    }
}
