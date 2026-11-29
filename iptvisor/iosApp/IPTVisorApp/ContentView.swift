import SwiftUI
import ComposeApp

struct ComposeView: UIViewControllerRepresentable {
    private let playbackBackend = IosHybridPlayerBackend()

    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController(playbackBackend: playbackBackend)
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}

struct ContentView: View {
    var body: some View {
        ComposeView()
            .ignoresSafeArea(.keyboard)
    }
}
