import SwiftUI
import UIKit
import WebKit
import AVFoundation

struct ContentView: View {
    var body: some View {
        RemoteWebView()
            .ignoresSafeArea()
            .background(Color.black)
            .statusBarHidden(true)
    }
}

private struct RemoteWebView: UIViewRepresentable {
    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> WKWebView {
        let contentController = WKUserContentController()
        contentController.add(context.coordinator, name: "ossNative")
        let bridge = WKUserScript(source: """
        (() => {
          const send = (method, value) => {
            try { window.webkit.messageHandlers.ossNative.postMessage({ method, value }); } catch (_) {}
          };
          Object.defineProperty(window, 'Native', {
            configurable: false,
            value: Object.freeze({
              model: () => 'iPhone',
              awake: (on) => send('awake', !!on),
              keyboard: (on) => send('keyboard', !!on),
              prepare: (video) => send('prepare', !!video),
              ring: (on) => send('ring', !!on),
              speaker: (on) => send('speaker', !!on)
            })
          });
        })();
        """, injectionTime: .atDocumentStart, forMainFrameOnly: true)
        contentController.addUserScript(bridge)

        let configuration = WKWebViewConfiguration()
        configuration.userContentController = contentController
        configuration.allowsInlineMediaPlayback = true
        configuration.mediaTypesRequiringUserActionForPlayback = []

        let webView = WKWebView(frame: .zero, configuration: configuration)
        webView.backgroundColor = .black
        webView.isOpaque = false
        webView.scrollView.backgroundColor = .black
        webView.scrollView.isScrollEnabled = false
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        webView.uiDelegate = context.coordinator
        webView.navigationDelegate = context.coordinator
        context.coordinator.webView = webView

        if let webRoot = Bundle.main.resourceURL?.appendingPathComponent("RemoteWeb", isDirectory: true) {
            webView.loadFileURL(webRoot.appendingPathComponent("index.html"), allowingReadAccessTo: webRoot)
        }
        return webView
    }

    func updateUIView(_ uiView: WKWebView, context: Context) {}

    static func dismantleUIView(_ uiView: WKWebView, coordinator: Coordinator) {
        UIApplication.shared.isIdleTimerDisabled = false
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        uiView.stopLoading()
        uiView.configuration.userContentController.removeScriptMessageHandler(forName: "ossNative")
        uiView.navigationDelegate = nil
        uiView.uiDelegate = nil
    }

    final class Coordinator: NSObject, WKScriptMessageHandler, WKUIDelegate, WKNavigationDelegate {
        weak var webView: WKWebView?

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard let body = message.body as? [String: Any],
                  let method = body["method"] as? String else { return }
            let value = body["value"] as? Bool ?? false
            DispatchQueue.main.async {
                switch method {
                case "awake":
                    UIApplication.shared.isIdleTimerDisabled = value
                case "keyboard":
                    if !value {
                        self.webView?.evaluateJavaScript("document.activeElement && document.activeElement.blur()")
                    }
                case "prepare":
                    self.prepareMedia(video: value)
                case "ring":
                    if value { UINotificationFeedbackGenerator().notificationOccurred(.warning) }
                case "speaker":
                    self.setCallAudio(enabled: value)
                default:
                    break
                }
            }
        }

        private func prepareMedia(video: Bool) {
            let audio = AVAudioSession.sharedInstance()
            if audio.recordPermission == .undetermined {
                audio.requestRecordPermission { _ in }
            }
            if video && AVCaptureDevice.authorizationStatus(for: .video) == .notDetermined {
                AVCaptureDevice.requestAccess(for: .video) { _ in }
            }
        }

        private func setCallAudio(enabled: Bool) {
            let audio = AVAudioSession.sharedInstance()
            do {
                if enabled {
                    try audio.setCategory(.playAndRecord, mode: .videoChat,
                                          options: [.defaultToSpeaker, .allowBluetooth, .allowBluetoothA2DP])
                    try audio.setActive(true)
                } else {
                    try audio.setActive(false, options: .notifyOthersOnDeactivation)
                }
            } catch {
                // Keep the system-selected route if a preferred route is unavailable.
            }
        }

        @available(iOS 15.0, *)
        func webView(_ webView: WKWebView,
                     requestMediaCapturePermissionFor origin: WKSecurityOrigin,
                     initiatedByFrame frame: WKFrameInfo,
                     type: WKMediaCaptureType,
                     decisionHandler: @escaping (WKPermissionDecision) -> Void) {
            let camera = AVCaptureDevice.authorizationStatus(for: .video)
            let microphone = AVAudioSession.sharedInstance().recordPermission

            func result(cameraStatus: AVAuthorizationStatus?, micStatus: AVAudioSession.RecordPermission?) -> WKPermissionDecision {
                if let status = cameraStatus, status == .denied || status == .restricted { return .deny }
                if let status = micStatus, status == .denied { return .deny }
                let cameraOK = cameraStatus == nil || cameraStatus == .authorized
                let micOK = micStatus == nil || micStatus == .granted
                return cameraOK && micOK ? .grant : .prompt
            }

            switch type {
            case .camera:
                decisionHandler(result(cameraStatus: camera, micStatus: nil))
            case .microphone:
                decisionHandler(result(cameraStatus: nil, micStatus: microphone))
            case .cameraAndMicrophone:
                decisionHandler(result(cameraStatus: camera, micStatus: microphone))
            @unknown default:
                decisionHandler(.deny)
            }
        }

        func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            guard let url = navigationAction.request.url else {
                decisionHandler(.cancel)
                return
            }
            decisionHandler(url.isFileURL ? .allow : .cancel)
        }
    }
}
