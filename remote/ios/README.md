# OSS Link for iOS

Experimental native iOS shell for the shared OSS Link Remote web client.

## Design

- SwiftUI app shell with a WKWebView.
- Bundles a snapshot of `remote/web` in `OSSLink/Resources/RemoteWeb`.
- Exposes the native bridge used by the Android shell: `model()`, `awake(on)`, `keyboard(on)`, `prepare(video)`, `ring(on)`, and `speaker(on)`.
- Pairing, QR parsing, PeerJS, WebRTC, calls, and screen/touch protocol remain in the shared web client.

## Build from Windows

Windows can edit the Swift project and run the GitHub Actions workflow. It cannot compile or sign an iOS app locally because Apple Xcode only runs on macOS.

1. Push the `remote/ios` project and `.github/workflows/ios-build.yml` to a GitHub repository.
2. Open **Actions → iOS Build** and run the workflow (or push a change under `remote/ios`).
3. Download the `OSSLink-iOS-unsigned-IPA` artifact from the completed run.

The workflow compiles an unsigned iPhone app and packages it as an `.ipa` archive containing `Payload/OSSLink.app`. The archive is for build verification; it is **not installable on a physical iPhone** until it is signed with an Apple development team and a matching provisioning profile.

## Local build

On macOS with Xcode 15 or newer, open `OSSLink.xcodeproj`, select an iPhone simulator or connected iPhone, and build. For a physical device, choose your Apple development Team under Signing & Capabilities.

## Verification and limitations

- The Swift project has previously passed an unsigned Xcode build. The GitHub Actions workflow provides a repeatable Windows-initiated build.
- Physical iPhone installation and camera, microphone, QR scanning, audio routing, and WebRTC tests remain pending.
- Verify that iOS WebKit permits `getUserMedia()` and WebRTC from the bundled local-file origin. If media capture is rejected, serve the bundled page from a trusted local HTTPS origin and test again.
- Background incoming-call notifications are not implemented. Calls require the app to remain open.
