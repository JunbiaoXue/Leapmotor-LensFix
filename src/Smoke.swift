import Darwin
import Foundation

@main struct Smoke {
  static func main() throws {
    signal(SIGPIPE, SIG_IGN)
    let args = CommandLine.arguments
    if args.count == 4 {
      precondition(ffdir == args[3], "Expected embedded media helpers")
      print("Testing embedded tools")
    }
    let movie = try Movie(URL(fileURLWithPath: args[1]))
    let folder = URL(fileURLWithPath: args[2])
    let player = Player()
    for i in 0...4 {
      for n in [78, 96, 114] {
        let t = Tune(view: i, fov: Double(n))
        let pos = n == 78 ? movie.frames - 1 : movie.frames / 2
        var painted = false
        try player.play(movie, start: pos, animate: false, tune: t, compare: true, stop: Stop()) {
          p in
          precondition(p.frame == pos && p.fixed.width == 768 && p.original?.width == 640)
          painted = true
        }
        precondition(painted)
        print(i, n, safeFOV(t.config))
      }
    }
    let stop = Stop()
    var frames = 0
    try player.play(
      movie, start: movie.frames - 15, animate: true, tune: Tune(), compare: true, stop: stop
    ) { _ in frames += 1 }
    precondition(frames > 5)
    print("preview frames", frames)
    do {
      _ = try exportMovie(movie, tune: Tune(), folder: folder, stop: stop) { _, _ in stop.cancel() }
      fatalError("cancel failed")
    } catch is CancellationError { print("cancel ok") }
    var outputs = Set<URL>()
    for view in [1, 2, 3, 4, 4] {
      let url = try exportMovie(movie, tune: Tune(view: view), folder: folder, stop: Stop()) {
        _, _ in
      }
      precondition(!outputs.contains(url))
      outputs.insert(url)
    }
    print("outputs", outputs.count)
  }
}
