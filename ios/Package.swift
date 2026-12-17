// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "Kazium",
    platforms: [
        .iOS(.v17)
    ],
    products: [
        .library(
            name: "Kazium",
            targets: ["Kazium"]
        )
    ],
    targets: [
        .target(
            name: "Kazium",
            path: "Kazium"
        )
    ]
)
