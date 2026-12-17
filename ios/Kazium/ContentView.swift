import SwiftUI

struct ContentView: View {
    var body: some View {
        NavigationView {
            KazviewWebView()
                .navigationTitle("Kazium Browser")
                .navigationBarTitleDisplayMode(.inline)
        }
    }
}
