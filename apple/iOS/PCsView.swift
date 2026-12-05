import SwiftUI

/// PC collegati, aggiunta con il codice di abbinamento e Horizon Account.
struct PCsView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var store: Store
    @State private var adding = false
    @AppStorage("deviceName") private var deviceName = ""

    var body: some View {
        NavigationStack {
            List {
                Section("I tuoi PC") {
                    ForEach(store.pcs) { pc in
                        HStack {
                            Image(systemName: "desktopcomputer").foregroundStyle(Color.hzAccent).frame(width: 28)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(pc.name)
                                Text(describe(pc)).font(.caption).foregroundStyle(.secondary)
                            }
                            Spacer()
                            if pc.id == store.selected?.id { Image(systemName: "checkmark").foregroundStyle(Color.hzAccent) }
                        }
                        .contentShape(Rectangle())
                        .onTapGesture { store.select(pc.id) }
                        .swipeActions {
                            Button("Dimentica", role: .destructive) { model.forget(pc.id) }
                        }
                    }
                    Button { adding = true } label: { Label("Aggiungi un PC con il codice", systemImage: "plus.circle.fill") }
                }
                Section {
                    NavigationLink { AccountView() } label: {
                        Label(store.account.map { "Horizon Account: \($0.email)" } ?? "Accedi a Horizon Account",
                              systemImage: "person.crop.circle.fill")
                    }
                } footer: {
                    Text("Con Horizon Account i tuoi PC compaiono da soli e puoi comandarli anche fuori casa. Senza account funziona solo nella stessa rete Wi-Fi.")
                }
                Section {
                    TextField(UIDevice.current.name, text: $deviceName)
                } header: { Text("Nome di questo iPhone") } footer: {
                    Text("Lo vedi sul PC quando approvi il dispositivo.")
                }
            }
            .navigationTitle("PC")
            .sheet(isPresented: $adding) { AddPCView() }
        }
    }

    func describe(_ pc: PCRecord) -> String {
        var parts: [String] = []
        if pc.auth != nil { parts.append("abbinato con codice") }
        if pc.account != nil { parts.append("Horizon Account") }
        if let a = pc.addresses.first { parts.append(a) }
        return parts.joined(separator: " · ")
    }
}

struct AddPCView: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @StateObject private var discovery = Discovery()
    @State private var target: FoundPC?
    @State private var manualHost = ""
    @State private var code = ""
    @State private var phase = ""      // "", "pairing", "waiting"
    @State private var error: String?

    var body: some View {
        NavigationStack {
            Form {
                if let t = target {
                    Section {
                        Text("Sul PC apri **Horizon Workspace** e premi **Abbina un dispositivo**. Scrivi qui il codice di 6 cifre che compare.")
                        TextField("Codice", text: $code)
                            .keyboardType(.numberPad)
                            .font(.system(.largeTitle, design: .monospaced).weight(.semibold))
                            .multilineTextAlignment(.center)
                            .onChange(of: code) { _, v in code = String(v.filter(\.isNumber).prefix(6)) }
                            .disabled(phase != "")
                    } header: { Text(t.name) } footer: { Text(verbatim: "\(t.addr):\(t.port)") }
                    Section {
                        if phase == "waiting" {
                            Label("Approva «\(model.deviceName)» sul PC…", systemImage: "hourglass")
                        }
                        Button(phase == "" ? "Abbina" : "Abbinamento in corso…") { pair(t) }
                            .disabled(code.count != 6 || phase != "")
                    }
                } else {
                    Section {
                        if discovery.found.isEmpty {
                            HStack {
                                Text(discovery.searching ? "Cerco i PC nella rete…" : "Nessun PC trovato")
                                    .foregroundStyle(.secondary)
                                if discovery.searching { Spacer(); ProgressView() }
                            }
                        }
                        ForEach(discovery.found) { f in
                            Button { target = f } label: {
                                Label { VStack(alignment: .leading) { Text(f.name); Text(f.addr).font(.caption).foregroundStyle(.secondary) } }
                                icon: { Image(systemName: "desktopcomputer") }
                            }
                        }
                        Button("Cerca di nuovo") { discovery.start() }.disabled(discovery.searching)
                    } header: { Text("PC nella rete") } footer: {
                        Text("L'iPhone deve essere nella stessa rete del PC. Se iOS chiede di trovare dispositivi nella rete locale, consenti.")
                    }
                    Section("Oppure scrivi l'indirizzo") {
                        TextField("es. 192.168.1.20", text: $manualHost)
                            .keyboardType(.numbersAndPunctuation).textInputAutocapitalization(.never).autocorrectionDisabled()
                        Button("Continua") { manual() }.disabled(manualHost.isEmpty)
                    }
                }
                if let e = error {
                    Section { Label(e, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.orange) }
                }
            }
            .navigationTitle("Aggiungi un PC")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Annulla") { dismiss() } } }
            .onAppear { discovery.start() }
        }
    }

    func manual() {
        error = nil
        var host = manualHost.trimmingCharacters(in: .whitespaces)
        var port = HZ.defaultPort
        if let i = host.lastIndex(of: ":"), !host.contains("]"), host.filter({ $0 == ":" }).count == 1,
           let p = Int(host[host.index(after: i)...]) {
            port = p
            host = String(host[..<i])
        }
        Task {
            do {
                let info = try await PCClient.info(host: host, port: port)
                target = FoundPC(addr: host, id: info.id, name: info.name, port: info.port)
            } catch { self.error = error.localizedDescription }
        }
    }

    func pair(_ t: FoundPC) {
        error = nil
        phase = "pairing"
        Task {
            do {
                var pc = try await PCClient.pair(host: t.addr, port: t.port, code: code, deviceName: model.deviceName,
                                                 kind: "phone") { phase = "waiting" }
                if let old = model.store.pcs.first(where: { $0.id == pc.id }) {
                    pc.account = old.account
                    pc.addresses += old.addresses.filter { !pc.addresses.contains($0) }
                }
                model.store.upsert(pc)
                model.store.select(pc.id)
                model.show(LastResult(text: "\(pc.name) abbinato", ok: true, date: Date()))
                dismiss()
            } catch {
                self.error = error.localizedDescription
                phase = ""
                code = ""
            }
        }
    }
}

struct AccountView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var store: Store
    @AppStorage("accountServer") private var server = ""
    @State private var email = ""
    @State private var password = ""
    @State private var register = false
    @State private var working = false
    @State private var error: String?

    var body: some View {
        Form {
            if let s = store.account {
                Section("Accesso") {
                    LabeledContent("Email", value: s.email)
                    LabeledContent("Server", value: s.server)
                }
                Section {
                    Button("Aggiorna i PC dell'account") { Task { await model.syncAccount() } }
                    Button("Esci", role: .destructive) { Task { await model.logout() } }
                } footer: {
                    Text("Ogni PC chiede una volta di approvare questo iPhone (notifica sul PC o app Horizon Workspace).")
                }
            } else {
                Section {
                    TextField("https://account.esempio.it", text: $server)
                        .keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                } header: { Text("Server di Horizon Account") } footer: {
                    Text("L'indirizzo del tuo server Horizon Account (vedi le istruzioni di Horizon Workspace). Lo stesso che usi sul PC.")
                }
                Section {
                    TextField("Email", text: $email)
                        .keyboardType(.emailAddress).textContentType(.username)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField("Password", text: $password).textContentType(register ? .newPassword : .password)
                    Toggle("Crea un nuovo account", isOn: $register)
                }
                Section {
                    Button(register ? "Crea account e accedi" : "Accedi") { login() }
                        .disabled(working || server.isEmpty || email.isEmpty || password.count < (register ? 8 : 1))
                }
                if let e = error {
                    Section { Label(e, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.orange) }
                }
            }
        }
        .navigationTitle("Horizon Account")
    }

    func login() {
        working = true
        error = nil
        Task {
            do {
                try await model.login(server: server, email: email, password: password, register: register)
                password = ""
            } catch { self.error = error.localizedDescription }
            working = false
        }
    }
}
