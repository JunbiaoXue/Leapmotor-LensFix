import CoreGraphics
import Darwin
import Foundation

let files = FileManager.default
let views = ["前视", "后视", "左视", "右视", "四路"]
let suffixes = ["h264", "264", "mp4", "mov", "m4v"]
struct Tune: Codable, Equatable {
  var view = 0, fov = 96.0, strength = 100.0, yaw = 0.0, down = 1.0, roll = 0.0
  var config: Settings {
    Settings(
      view: Int32(view), fov: fov, strength: strength / 100, yaw: yaw, down: down, roll: roll)
  }
  var width: Int { view == 4 ? 1920 : 960 }
}
struct Failure: LocalizedError {
  let errorDescription: String?
  init(_ text: String) { errorDescription = text }
}
final class Stop {
  private let lock = NSLock()
  private var stop = false
  func cancel() {
    lock.lock()
    stop = true
    lock.unlock()
  }
  var cancelled: Bool {
    lock.lock()
    defer { lock.unlock() }
    return stop
  }
  func check() throws { if cancelled { throw CancellationError() } }
}
let ffdir = [
  Bundle.main.bundleURL.appendingPathComponent("Contents/Helpers").path,
  "/opt/homebrew/bin", "/usr/local/bin", "/usr/bin"
].first { dir in
  ["ffmpeg", "ffprobe"].allSatisfy { files.isExecutableFile(atPath: dir + "/" + $0) }
}
func task(
  _ args: [String], probe: Bool = false, input: Pipe? = nil, output: Pipe? = nil,
  log: FileHandle? = nil
) throws -> Process {
  guard let dir = ffdir else { throw Failure("未找到 FFmpeg 和 ffprobe，请先安装 Homebrew 版 FFmpeg。") }
  let p = Process()
  p.executableURL = URL(fileURLWithPath: dir + (probe ? "/ffprobe" : "/ffmpeg"))
  p.arguments = ["-v", "error"] + (probe ? [] : ["-nostdin"]) + args
  p.standardInput = input?.fileHandleForReading ?? FileHandle.nullDevice
  p.standardOutput = output?.fileHandleForWriting ?? FileHandle.nullDevice
  p.standardError = log ?? FileHandle.nullDevice
  try p.run()
  input?.fileHandleForReading.closeFile()
  output?.fileHandleForWriting.closeFile()
  return p
}
func run(_ args: [String], probe: Bool = false) throws -> Data {
  let pipe = Pipe()
  let p = try task(args, probe: probe, output: pipe)
  let bytes = pipe.fileHandleForReading.readDataToEndOfFile()
  p.waitUntilExit()
  guard p.terminationStatus == 0 else { throw Failure("读取视频失败，请检查文件是否完整、可读，以及可用磁盘空间。") }
  return bytes
}
func tempURL(_ ext: String) -> URL {
  files.temporaryDirectory.appendingPathComponent("LensFix-" + UUID().uuidString + "." + ext)
}
final class Movie {
  let source: URL, url: URL
  let width: Int, height: Int, frames: Int, rate: String, fps: Double, audio: Bool
  var duration: Double { Double(frames) / fps }
  var size: Int { width * height * 3 / 2 }
  init(_ file: URL) throws {
    source = file
    let raw = ["h264", "264"].contains(file.pathExtension.lowercased())
    let work = raw ? tempURL("mp4") : file
    url = work
    var ready = false
    defer { if raw && !ready { try? files.removeItem(at: work) } }
    if raw {
      _ = try run([
        "-xerror", "-r", "25", "-i", file.path, "-map", "0:v:0", "-c:v", "copy", "-n", work.path,
      ])
    }
    let json = try run(
      [
        "-show_entries", "stream=codec_type,width,height,avg_frame_rate,nb_frames,duration", "-of",
        "json", work.path,
      ], probe: true)
    let obj = try JSONSerialization.jsonObject(with: json) as? [String: Any]
    let tracks = obj?["streams"] as? [[String: Any]] ?? []
    guard let track = tracks.first(where: { $0["codec_type"] as? String == "video" }),
      let w = track["width"] as? Int, let h = track["height"] as? Int,
      w * 4 == h * 5, w % 4 == 0, h % 4 == 0, w <= 4096, w >= 480
    else { throw Failure("请选择零跑 5:4 四路拼图录像，例如 1920 × 1536。") }
    width = w
    height = h
    audio = tracks.contains { $0["codec_type"] as? String == "audio" }
    let r = track["avg_frame_rate"] as? String ?? ""
    let f = r.split(separator: "/").compactMap { Double($0) }
    guard f.count == 2, f[1] > 0, (1...120).contains(f[0] / f[1]) else { throw Failure("无法识别帧率。") }
    rate = r
    fps = f[0] / f[1]
    let seconds = Double(track["duration"] as? String ?? "") ?? 0
    frames = Int(track["nb_frames"] as? String ?? "") ?? Int((seconds * fps).rounded())
    guard frames > 0 else { throw Failure("无法读取视频时长。") }
    ready = true
  }
  deinit { if url != source { try? files.removeItem(at: url) } }
}
final class Reader {
  let p: Process, pipe = Pipe()
  var data: Data
  init(_ movie: Movie, at frame: Int = 0) throws {
    data = Data(count: movie.size)
    let seek = frame > 0 ? ["-ss", String(Double(frame) / movie.fps)] : []
    p = try task(
      ["-xerror", "-threads", "4"] + seek + [
        "-noautorotate", "-i", movie.url.path, "-map", "0:v:0", "-fps_mode", "passthrough",
        "-pix_fmt", "yuv420p", "-f", "rawvideo", "pipe:1",
      ], output: pipe)
  }
  func next() throws -> Bool {
    let fd = pipe.fileHandleForReading.fileDescriptor
    return try data.withUnsafeMutableBytes { buf in
      var total = 0
      while total < buf.count {
        let n = Darwin.read(fd, buf.baseAddress! + total, buf.count - total)
        if n < 0 && errno == EINTR { continue }
        if n == 0 && total == 0 { return false }
        guard n > 0 else { throw Failure("视频帧读取不完整。") }
        total += n
      }
      return true
    }
  }
  deinit {
    pipe.fileHandleForReading.closeFile()
    if p.isRunning { p.terminate() }
    p.waitUntilExit()
  }
}
final class Rectifier {
  let map: OpaquePointer, w: Int, h: Int
  var data: Data
  init(_ movie: Movie, _ tune: Tune, _ width: Int) throws {
    w = width
    h = width * 9 / 16
    guard let m = makeLens(Int32(movie.width), Int32(movie.height), Int32(w), Int32(h), tune.config)
    else { throw Failure("可用内存不足。") }
    map = m
    data = Data(count: w * h * 3 / 2)
  }
  func apply(_ input: Data) {
    data.withUnsafeMutableBytes { (dst: UnsafeMutableRawBufferPointer) in
      input.withUnsafeBytes { (src: UnsafeRawBufferPointer) in
        transformFrame(
          map, src.baseAddress!.assumingMemoryBound(to: UInt8.self),
          dst.baseAddress!.assumingMemoryBound(to: UInt8.self))
      }
    }
  }
  deinit { releaseLens(map) }
}
func imageRGB(_ bytes: Data, _ w: Int, _ h: Int, _ view: Int, _ width: Int, _ height: Int)
  -> CGImage
{
  var rgb = Data(count: width * height * 4)
  rgb.withUnsafeMutableBytes { (dst: UnsafeMutableRawBufferPointer) in
    bytes.withUnsafeBytes { (src: UnsafeRawBufferPointer) in
      renderRGB(
        src.baseAddress!.assumingMemoryBound(to: UInt8.self), Int32(w), Int32(h), Int32(view),
        dst.baseAddress!.assumingMemoryBound(to: UInt8.self), Int32(width), Int32(height))
    }
  }
  return CGImage(
    width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4,
    space: CGColorSpaceCreateDeviceRGB(),
    bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue),
    provider: CGDataProvider(data: rgb as CFData)!, decode: nil, shouldInterpolate: true,
    intent: .defaultIntent)!
}
let hardware: Bool = {
  (try? run([
    "-f", "lavfi", "-i", "color=s=960x540:r=25", "-frames:v", "2", "-c:v", "h264_videotoolbox",
    "-b:v", "4M", "-f", "null", "-",
  ])) != nil
}()
func exportMovie(
  _ movie: Movie, tune: Tune, folder: URL, stop: Stop, progress: (Double, String) -> Void
) throws -> URL {
  let w = tune.width
  let h = w * 9 / 16
  let lens = try Rectifier(movie, tune, w)
  func encode(_ vt: Bool) throws -> URL {
    let file = folder.appendingPathComponent(".LensFix-" + UUID().uuidString + ".mp4")
    let log = tempURL("log")
    files.createFile(atPath: log.path, contents: nil)
    let errors = try FileHandle(forWritingTo: log)
    defer {
      try? errors.close()
      try? files.removeItem(at: log)
      try? files.removeItem(at: file)
    }
    var args = [
      "-f", "rawvideo", "-pix_fmt", "yuv420p", "-video_size", "\(w)x\(h)", "-framerate", movie.rate,
      "-i", "pipe:0",
    ]
    if movie.audio {
      args += ["-i", movie.url.path, "-map", "0:v", "-map", "1:a:0", "-c:a", "aac", "-b:a", "160k"]
    }
    args +=
      vt
      ? ["-c:v", "h264_videotoolbox", "-b:v", w == 960 ? "4M" : "12M"]
      : ["-c:v", "libx264", "-preset", "veryfast", "-crf", "17", "-threads", "5"]
    args += ["-pix_fmt", "yuv420p", "-movflags", "+faststart", "-n", file.path]
    let input = Pipe()
    let reader = try Reader(movie)
    let encoder = try task(args, input: input, log: errors)
    let writer = input.fileHandleForWriting
    defer {
      try? writer.close()
      if encoder.isRunning {
        encoder.terminate()
        encoder.waitUntilExit()
      }
    }
    var count = 0
    while try reader.next() {
      try stop.check()
      lens.apply(reader.data)
      try writer.write(contentsOf: lens.data)
      count += 1
      if count % 10 == 1 {
        progress(min(0.995, Double(count) / Double(movie.frames)), vt ? "Apple 硬件编码" : "软件编码")
      }
    }
    try writer.close()
    encoder.waitUntilExit()
    reader.p.waitUntilExit()
    try stop.check()
    guard encoder.terminationStatus == 0, reader.p.terminationStatus == 0, count == movie.frames
    else {
      let info = (try? String(contentsOf: log, encoding: .utf8)) ?? ""
      throw Failure("导出未完成，已读 \(count) / \(movie.frames) 帧。" + String(info.prefix(220)))
    }
    let name = movie.source.deletingPathExtension().lastPathComponent + "_" + views[tune.view]
    var index = 1
    while true {
      let url = folder.appendingPathComponent(name + (index == 1 ? "" : "_\(index)") + ".mp4")
      if !files.fileExists(atPath: url.path) {
        try files.moveItem(at: file, to: url)
        return url
      }
      index += 1
    }
  }
  try stop.check()
  if hardware {
    do { return try encode(true) } catch { try stop.check() }
  }
  return try encode(false)
}
