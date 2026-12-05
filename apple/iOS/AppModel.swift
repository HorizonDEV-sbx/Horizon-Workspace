/*
 * Logica dell'app iPhone: aggiorna cataloghi e stato dei PC, esegue le azioni, gestisce Horizon Account
 * e i collegamenti horizonws:// aperti dai widget.
 */
import Foundation
import SwiftUI
import UIKit
import WidgetKit

@MainActor
final class AppModel: ObservableObject {
    let store = Store.shared
    @Published var toast: LastResult?
    @Published var busy: Set<String> = []          // azioni in corso
    @Published var pendingConfirm: WidgetButton?   // azione da confermare (spegni, riavvia…)
    @Published var refreshing = false
    @Published var lastError: String?

    var deviceName: String {
        let saved = UserDefaults.standard.string(forKey: "deviceName") ?? ""
        return saved.isEmpty ? UIDevice.current.name : saved
    }

    init() {
        store.onSave = { WatchSync.shared.push($0) }
    }

    // ---------- aggiornamento ----------

    func refreshAll() async {
        refreshing = true
        defer { refreshing = false }
        await syncAccount()
        await withTaskGroup(of: Void.self) { g in
            for pc in store.pcs { g.addTask { await self.refresh(pc.id) } }
        }
    }

    func refresh(_ id: String) async {
        guard let pc = store.pcs.first(where: { $0.id == id }) else { return }
        do {
            let (cat, host) = try await PCClient.catalog(pc, account: store.account)
            let st = try? await PCClient.status(pc, account: store.account)
            store.update(pc: id) { p in
                p.catalog = cat
                p.name = cat.pc.name
                if let st { p.status = st }
                p.updated = Date()
                if let h = host, let i = p.addresses.firstIndex(of: h), i > 0 {
                    p.addresses.remove(at: i)
                    p.addresses.insert(h, at: 0)
                }
            }
            lastError = nil
        } catch {
            lastError = "\(pc.name): \(error.localizedDescription)"
        }
    }

    func refreshStatus(_ id: String) async {
        guard let pc = store.pcs.first(where: { $0.id == id }),
              let st = try? await PCClient.status(pc, account: store.account) else { return }
        let needCatalog = (st.revision ?? 0) != (pc.catalog?.revision ?? -1)
        store.update(pc: id) { $0.status = st }
        if needCatalog { await refresh(id) }
    }

    // ---------- azioni ----------

    func tap(_ b: WidgetButton) {
        if b.confirm { pendingConfirm = b } else { Task { await run(b) } }
    }

    func run(_ b: WidgetButton) async {
        busy.insert(b.id)
        defer { busy.remove(b.id) }
        let r = await Actions.run(pcId: b.pcId, action: b.action)
        store.reload()
        WidgetCenter.shared.reloadAllTimelines()
        show(r)
        if r.ok, b.action.hasPrefix("media.") || b.action.hasPrefix("volume.") {
            try? await Task.sleep(nanoseconds: 400_000_000)
            await refreshStatus(b.pcId)
        }
    }

    func setProfile(_ pcId: String, _ profile: String) async {
        let r = await Actions.setProfile(pcId: pcId, profile: profile)
        store.reload()
        WidgetCenter.shared.reloadAllTimelines()
        WatchSync.shared.push(store.data)
        if !r.ok { show(r) }
    }

    func saveProfiles(_ pcId: String, _ profiles: [Profile], active: String? = nil) async -> Bool {
        guard let pc = store.pcs.first(where: { $0.id == pcId }) else { return false }
        do {
            let cat = try await PCClient.saveProfiles(pc, profiles, active: active, account: store.account)
            store.update(pc: pcId) { $0.catalog = cat }
            show(LastResult(text: "Profili salvati sul PC", ok: true, date: Date()))
            return true
        } catch {
            show(LastResult(text: error.localizedDescription, ok: false, date: Date()))
            return false
        }
    }

    func show(_ r: LastResult) {
        toast = r
        let t = r.date
        Task {
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            if toast?.date == t { toast = nil }
        }
    }

    // ---------- collegamenti dai widget ----------

    func open(_ url: URL) {
        guard url.scheme == HZ.urlScheme,
              let q = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems else { return }
        let v = { (n: String) in q.first { $0.name == n }?.value }
        guard let pcId = v("pc"), let pc = store.pcs.first(where: { $0.id == pcId }) else { return }
        store.select(pcId)
        if url.host == "run", let a = v("action") {
            let info = pc.action(a)
            pendingConfirm = WidgetButton(pcId: pcId, action: a, label: info?.label ?? a,
                                          symbol: info?.symbol ?? "questionmark", confirm: true)
        } else if url.host == "profile", let p = v("profile") {
            Task { await setProfile(pcId, p) }
        }
    }

    // ---------- Horizon Account ----------

    func login(server: String, email: String, password: String, register: Bool) async throws {
        let s = try await Account.login(server: server, email: email, password: password, register: register,
                                        deviceName: deviceName, kind: "phone")
        store.mutate { $0.account = s }
        await syncAccount()
        await refreshAll()
    }

    func logout() async {
        guard let s = store.account else { return }
        await Account.logout(s)
        store.mutate { d in
            d.account = nil
            for i in d.pcs.indices { d.pcs[i].account = nil }
            d.pcs.removeAll { $0.auth == nil }
            if !d.pcs.contains(where: { $0.id == d.selectedPC }) { d.selectedPC = d.pcs.first?.id }
        }
    }

    func syncAccount() async {
        guard let s = store.account else { return }
        do {
            let list = try await Account.pcs(s)
            store.mutate { Account.merge(list, into: &$0) }
        } catch let e as HZError where e.code == "unauthorized" {
            store.mutate { $0.account = nil }
            lastError = "Accesso a Horizon Account scaduto: accedi di nuovo"
        } catch {
            lastError = error.localizedDescription
        }
    }

    func forget(_ pcId: String) { store.remove(pc: pcId) }
}
