import Foundation
import ImageIO

// Each modern ICNS element wraps one PNG. Keep standard and Retina slots distinct.
let slots = [
  ("icp4", 16), ("ic11", 32), ("icp5", 32), ("ic12", 64), ("ic07", 128),
  ("ic13", 256), ("ic08", 256), ("ic14", 512), ("ic09", 512), ("ic10", 1024),
]
func chunk(_ type: String, _ body: Data) -> Data {
  var size = UInt32(8 + body.count).bigEndian
  var bytes = Data(type.utf8)
  bytes.append(Data(bytes: &size, count: 4))
  bytes.append(body)
  return bytes
}
let source = URL(fileURLWithPath: CommandLine.arguments[1])
let output = URL(fileURLWithPath: CommandLine.arguments[2])
guard let image = CGImageSourceCreateWithURL(source as CFURL, nil) else {
  fatalError("Expected PNG artwork")
}
var entries = Data()
for (type, pixels) in slots {
  let options =
    [
      kCGImageSourceCreateThumbnailFromImageAlways: true,
      kCGImageSourceThumbnailMaxPixelSize: pixels,
    ] as CFDictionary
  guard let thumb = CGImageSourceCreateThumbnailAtIndex(image, 0, options),
    thumb.width == pixels, thumb.height == pixels
  else { fatalError("Expected square artwork at least 1024 px wide") }
  let buffer = NSMutableData()
  let encoder = CGImageDestinationCreateWithData(buffer, "public.png" as CFString, 1, nil)!
  CGImageDestinationAddImage(encoder, thumb, nil)
  precondition(CGImageDestinationFinalize(encoder))
  entries.append(chunk(type, buffer as Data))
}
try chunk("icns", entries).write(to: output, options: .atomic)
