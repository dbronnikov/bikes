import SwiftUI
#if canImport(UIKit)
import UIKit
typealias PlatformColor = UIColor
#elseif canImport(AppKit)
import AppKit
typealias PlatformColor = NSColor
#endif
#if os(macOS)
import IOKit.pwr_mgt
#endif

@MainActor
final class IdleSleepGuard {
    static let shared = IdleSleepGuard()

    private var activeCount: Int = 0
    #if os(macOS)
    private var assertionID: IOPMAssertionID = 0
    #endif

    var isActive: Bool {
        activeCount > 0
    }

    private init() {}

    func acquire(reason: String = "BayRide active indoor cycling session") {
        if activeCount == 0 {
            #if os(macOS)
            var newID: IOPMAssertionID = 0
            let status = IOPMAssertionCreateWithName(
                kIOPMAssertionTypePreventUserIdleDisplaySleep as CFString,
                IOPMAssertionLevel(kIOPMAssertionLevelOn),
                reason as CFString,
                &newID
            )
            if status == kIOReturnSuccess {
                assertionID = newID
            } else {
                assertionID = 0
            }
            #elseif canImport(UIKit)
            UIApplication.shared.isIdleTimerDisabled = true
            #endif
        }
        activeCount += 1
    }

    func release() {
        guard activeCount > 0 else { return }
        activeCount -= 1
        if activeCount == 0 {
            #if os(macOS)
            if assertionID != 0 {
                IOPMAssertionRelease(assertionID)
                assertionID = 0
            }
            #elseif canImport(UIKit)
            UIApplication.shared.isIdleTimerDisabled = false
            #endif
        }
    }
}

#if os(macOS)
@MainActor
enum PlatformFileExport {
    static func copyFile(from sourceURL: URL, to destinationURL: URL, fileManager: FileManager = .default) throws {
        if fileManager.fileExists(atPath: destinationURL.path) {
            try fileManager.removeItem(at: destinationURL)
        }
        try fileManager.copyItem(at: sourceURL, to: destinationURL)
    }

    @discardableResult
    static func saveFile(from sourceURL: URL, suggestedFileName: String? = nil) throws -> URL? {
        let panel = NSSavePanel()
        panel.canCreateDirectories = true
        panel.nameFieldStringValue = suggestedFileName ?? sourceURL.lastPathComponent
        guard panel.runModal() == .OK, let destinationURL = panel.url else {
            return nil
        }
        try copyFile(from: sourceURL, to: destinationURL)
        return destinationURL
    }
}
#endif

extension View {
    @ViewBuilder
    func inlineNavigationBarTitleDisplayMode() -> some View {
        #if os(iOS)
        self.navigationBarTitleDisplayMode(.inline)
        #else
        self
        #endif
    }

    @ViewBuilder
    func largeNavigationBarTitleDisplayMode() -> some View {
        #if os(iOS)
        self.navigationBarTitleDisplayMode(.large)
        #else
        self
        #endif
    }

    @ViewBuilder
    func platformInsetGroupedListStyle() -> some View {
        #if os(iOS)
        self.listStyle(.insetGrouped)
        #else
        self.listStyle(.inset)
        #endif
    }

    @ViewBuilder
    func platformNumericKeyboard() -> some View {
        #if os(iOS)
        self.keyboardType(.numberPad)
        #else
        self
        #endif
    }

    @ViewBuilder
    func platformNoAutocapitalization() -> some View {
        #if os(iOS)
        self.textInputAutocapitalization(.never)
        #else
        self
        #endif
    }

    @ViewBuilder
    func platformGroupedFormStyle() -> some View {
        #if os(macOS)
        self.formStyle(.grouped)
        #else
        self
        #endif
    }
}

extension ToolbarItemPlacement {
    static var platformTrailing: ToolbarItemPlacement {
        #if os(iOS)
        .topBarTrailing
        #else
        .primaryAction
        #endif
    }

    static var platformLeading: ToolbarItemPlacement {
        #if os(iOS)
        .topBarLeading
        #else
        .cancellationAction
        #endif
    }
}
