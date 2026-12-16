import SwiftUI
import UniformTypeIdentifiers

struct Preview {
  let fixed: CGImage, original: CGImage?, frame: Int
}
// Keep one paused frame in memory. Only the serial preview queue touches this cache.
final class Player {
  var last: Data?, index = -1
  weak var source: Movie?
  func play(
    _ movie: Movie, start: Int, animate: Bool, tune: Tune, compare: Bool, stop: Stop,
    emit: @escaping (Preview) -> Void
  ) throws {
    try stop.check()
    let lens = try Rectifier(movie, tune, compare ? 768 : 1024)
    func paint(_ bytes: Data, _ n: Int) {
      lens.apply(bytes)
      let fixed = imageRGB(lens.data, lens.w, lens.h, 4, lens.w, lens.h)
      let original = compare ? imageRGB(bytes, movie.width, movie.height, tune.view, 640, 512) : nil
      emit(Preview(fixed: fixed, original: original, frame: n))
    }
    try stop.check()
    if !animate, movie === source, index == start, let bytes = last {
      paint(bytes, start)
      return
    }
    let reader = try Reader(movie, at: start)
    var n = start
    var begin = ProcessInfo.processInfo.systemUptime
    while !stop.cancelled, n < movie.frames, try reader.next() {
      if n == start { begin = ProcessInfo.processInfo.systemUptime }
      let delay = begin + Double(n - start) / movie.fps - ProcessInfo.processInfo.systemUptime
      if delay > 0 { Thread.sleep(forTimeInterval: delay) }
      try stop.check()
      if delay > -0.07 || !animate || n == movie.frames - 1 {
        last = nil
        paint(reader.data, n)
        if !animate || n == movie.frames - 1 {
          last = reader.data
          source = movie
          index = n
        }
      }
      if !animate { return }
      n += 1
    }
    if !stop.cancelled && n == start { throw Failure("此位置无法读取，请尝试其他时间点。") }
  }
}
final class Session: ObservableObject {
  @Published var clips: [URL] = []
  @Published var selected: URL?
  @Published var movie: Movie?
  @Published var preview: Preview?
  @Published var frame = 0.0
  @Published var playing = false
  @Published var compare = false { didSet { refresh() } }
  @Published var tune: Tune =
    (UserDefaults.standard.data(forKey: "tune").flatMap {
      try? JSONDecoder().decode(Tune.self, from: $0)
    }) ?? Tune()
  {
    didSet {
      UserDefaults.standard.set(try? JSONEncoder().encode(tune), forKey: "tune")
      refresh(delay: 0.045)
    }
  }
  @Published var busy = false
  @Published var loading = false
  @Published var progress = 0.0
  @Published var status = ""
  @Published var problem = ""
  @Published var previewError = ""
  @Published var saved: [URL] = []
  @Published var targeted = false
  var loadID = UUID(), playback = Stop(), job = Stop()
  let queue = DispatchQueue(label: "video.preview", qos: .userInitiated)
  let player = Player()
  func autoLoad() {
    guard clips.isEmpty else { return }
    let defaults = UserDefaults.standard
    let path =
      defaults.string(forKey: "lastFolder") ?? Bundle.main.object(
        forInfoDictionaryKey: "LensFixInitialDirectory") as? String
    guard let path, !path.isEmpty, files.fileExists(atPath: path) else { return }
    add([URL(fileURLWithPath: path, isDirectory: true)])
  }
  func choose() {
    let panel = NSOpenPanel()
    panel.canChooseDirectories = true
    panel.canChooseFiles = true
    panel.allowsMultipleSelection = true
    panel.prompt = "导入"
    panel.message = "选择四路录像或包含录像的文件夹"
    if panel.runModal() == .OK { add(panel.urls) }
  }
  func add(_ urls: [URL]) {
    guard !busy else { return }
    var found: [URL] = []
    for u in urls {
      var dir: ObjCBool = false
      guard files.fileExists(atPath: u.path, isDirectory: &dir) else { continue }
      let items =
        dir.boolValue
        ? ((try? files.contentsOfDirectory(
          at: u, includingPropertiesForKeys: nil, options: .skipsHiddenFiles)) ?? []) : [u]
      found += items.filter { suffixes.contains($0.pathExtension.lowercased()) }.map {
        $0.standardizedFileURL
      }
    }
    found.sort {
      $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending
    }
    guard let first = found.first else {
      problem = "未找到 .h264、.264、.mp4 或 .mov 录像。"
      return
    }
    if urls.count == 1,
      (try? urls[0].resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true
    {
      UserDefaults.standard.set(urls[0].path, forKey: "lastFolder")
    } else {
      UserDefaults.standard.set("", forKey: "lastFolder")
    }
    for item in found where !clips.contains(item) { clips.append(item) }
    select(first)
  }
  func clear() {
    loadID = UUID()
    playback.cancel()
    loading = false
    playing = false
    selected = nil
    movie = nil
    preview = nil
    frame = 0
    previewError = ""
    clips.removeAll()
    UserDefaults.standard.set("", forKey: "lastFolder")
  }
  func select(_ file: URL) {
    guard !busy else { return }
    playback.cancel()
    playing = false
    preview = nil
    movie = nil
    previewError = ""
    frame = 0
    selected = file
    loading = true
    let id = UUID()
    loadID = id
    queue.async {
      let result = Result { try Movie(file) }
      DispatchQueue.main.async {
        guard self.loadID == id else { return }
        self.loading = false
        switch result {
        case .success(let m):
          self.movie = m
          self.refresh()
        case .failure(let e): self.previewError = e.localizedDescription
        }
      }
    }
  }
  func refresh(delay: Double = 0) {
    playback.cancel()
    guard let movie = movie else { return }
    let stop = Stop()
    playback = stop
    let first = Int(frame.rounded())
    let animate = playing
    let t = tune
    let compare = compare
    previewError = ""
    queue.asyncAfter(deadline: .now() + delay) {
      guard !stop.cancelled else { return }
      do {
        try self.player.play(
          movie, start: first, animate: animate, tune: t, compare: compare, stop: stop
        ) { result in
          DispatchQueue.main.async {
            if !stop.cancelled {
              self.preview = result
              self.frame = Double(result.frame)
            }
          }
        }
        DispatchQueue.main.async { if !stop.cancelled { self.playing = false } }
      } catch {
        DispatchQueue.main.async {
          if !stop.cancelled {
            self.playing = false
            self.previewError = error.localizedDescription
          }
        }
      }
    }
  }
  func toggle() {
    if playing {
      playback.cancel()
      playing = false
    } else {
      if Int(frame) >= (movie?.frames ?? 1) - 1 { frame = 0 }
      playing = true
      refresh()
    }
  }
  func seek(_ value: Double) {
    playing = false
    frame = max(0, min(value, Double((movie?.frames ?? 1) - 1))).rounded()
    refresh(delay: 0.075)
  }
  func preset(_ fov: Double) { tune = Tune(view: tune.view, fov: fov) }
  func save(_ all: Bool) {
    guard let file = selected, !busy else { return }
    if playing { toggle() }
    let panel = NSOpenPanel()
    panel.canCreateDirectories = true
    panel.canChooseFiles = false
    panel.canChooseDirectories = true
    panel.prompt = "导出到这里"
    panel.message = "选择保存位置，重名文件将自动编号"
    panel.directoryURL =
      saved.first?.deletingLastPathComponent() ?? file.deletingLastPathComponent()
    guard panel.runModal() == .OK, let dir = panel.url else { return }
    let list = all ? clips : [file]
    let stop = Stop()
    let t = tune
    let active = movie
    busy = true
    saved = []
    progress = 0
    job = stop
    status = "准备导出…"
    DispatchQueue.global(qos: .userInitiated).async {
      var done: [URL] = []
      var errors: [String] = []
      for (i, clip) in list.enumerated() {
        if stop.cancelled { break }
        do {
          let m: Movie
          if let active = active, active.source == clip { m = active } else { m = try Movie(clip) }
          let url = try exportMovie(m, tune: t, folder: dir, stop: stop) { value, mode in
            DispatchQueue.main.async {
              self.progress = (Double(i) + value) / Double(list.count)
              self.status = "正在导出 \(i+1) / \(list.count)  ·  \(mode)  ·  \(Int(self.progress*100))%"
            }
          }
          done.append(url)
        } catch {
          if !stop.cancelled {
            errors.append(clip.lastPathComponent + "  " + error.localizedDescription)
          }
        }
      }
      let results = done
      let failures = errors
      DispatchQueue.main.async {
        self.busy = false
        self.saved = results
        self.status = (stop.cancelled ? "已取消，保留" : "已导出") + " \(results.count) 个视频"
        if !failures.isEmpty { self.problem = failures.joined(separator: "\n") }
      }
    }
  }
}
