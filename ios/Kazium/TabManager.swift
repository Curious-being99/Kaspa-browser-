import Foundation
import Combine

public class TabManager: ObservableObject {
    @Published public var tabs: [String] = ["https://kaspa.org"]
    @Published public var activeIndex: Int = 0

    public init() {}

    public func addTab(url: String) {
        tabs.append(url)
        activeIndex = tabs.count - 1
    }

    public func closeTab(at index: Int) {
        guard tabs.count > 1 else { return }
        tabs.remove(at: index)
        activeIndex = min(activeIndex, tabs.count - 1)
    }
}
