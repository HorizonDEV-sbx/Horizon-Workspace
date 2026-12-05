/*
 * iPhone → Apple Watch: manda all'orologio i PC abbinati (con le chiavi) e la sessione di Horizon Account
 * con WatchConnectivity (canale cifrato di Apple tra iPhone e Watch abbinati). Se l'orologio non riesce
 * a raggiungere il PC da solo, chiede all'iPhone di eseguire l'azione.
 */
import Foundation
import WatchConnectivity

final class WatchSync: NSObject, WCSessionDelegate {
    static let shared = WatchSync()

    func start() {
        guard WCSession.isSupported() else { return }
        WCSession.default.delegate = self
        WCSession.default.activate()
    }

    func push(_ d: StoreData) {
        // isWatchAppInstalled non basta: a volte è falso finché l'app dell'orologio non parte la prima volta
        guard WCSession.isSupported(), WCSession.default.activationState == .activated,
              WCSession.default.isPaired else { return }
        var copy = d
        copy.last = nil
        guard let data = StoreFile.encode(copy) else { return }
        try? WCSession.default.updateApplicationContext(["store": data])
    }

    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {
        if state == .activated { push(StoreFile.load()) }
    }

    func sessionDidBecomeInactive(_ session: WCSession) {}
    func sessionDidDeactivate(_ session: WCSession) { WCSession.default.activate() }
    func sessionWatchStateDidChange(_ session: WCSession) { push(StoreFile.load()) }
    /// L'app dell'orologio si è aperta: le mandiamo subito i dati più recenti.
    func sessionReachabilityDidChange(_ session: WCSession) { if session.isReachable { push(StoreFile.load()) } }

    /// L'orologio chiede di eseguire un'azione o cambiare profilo, oppure i dati aggiornati.
    func session(_ session: WCSession, didReceiveMessage message: [String: Any], replyHandler: @escaping ([String: Any]) -> Void) {
        Task {
            if let pc = message["pc"] as? String, let action = message["run"] as? String {
                let r = await Actions.run(pcId: pc, action: action)
                replyHandler(["ok": r.ok, "text": r.text])
            } else if let pc = message["pc"] as? String, let profile = message["profile"] as? String {
                let r = await Actions.setProfile(pcId: pc, profile: profile)
                replyHandler(["ok": r.ok, "text": r.text])
            } else {
                push(StoreFile.load())
                replyHandler(["ok": true])
            }
            await MainActor.run { Store.shared.reload() }
        }
    }
}
