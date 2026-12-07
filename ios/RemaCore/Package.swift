// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "RemaCore",
    platforms: [
        .iOS(.v16),
        .macOS(.v13),
    ],
    products: [
        .library(name: "RemaCore", targets: ["RemaCore"]),
    ],
    targets: [
        .target(
            name: "RemaCore",
            path: "Sources/RemaCore"
        ),
        .testTarget(
            name: "RemaCoreTests",
            dependencies: ["RemaCore"],
            path: "Tests/RemaCoreTests"
        ),
    ]
)
