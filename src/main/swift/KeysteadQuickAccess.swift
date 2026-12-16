import Carbon
import AppKit

let app = NSApplication.shared
app.setActivationPolicy(.prohibited)

// Register one chord. No general keyboard event tap or accessibility permission is needed.
var event = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
var reference: EventHotKeyRef?
let identifier = EventHotKeyID(signature: 0x4b535444, id: 1)
let target = GetApplicationEventTarget()
guard InstallEventHandler(target, { _, _, _ in
    print("open")
    fflush(stdout)
    return noErr
}, 1, &event, nil, nil) == noErr,
RegisterEventHotKey(UInt32(kVK_ANSI_K), UInt32(cmdKey | optionKey), identifier, target, 0, &reference) == noErr else {
    exit(1)
}
// The parent's pipe closes on normal exit and on a crash.
DispatchQueue.global().async {
    _ = FileHandle.standardInput.readDataToEndOfFile()
    exit(0)
}
print("ready")
fflush(stdout)
app.run()
