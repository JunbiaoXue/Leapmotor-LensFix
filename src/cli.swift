import Darwin
import Foundation

@main struct CLI {
  static func main() throws {
    signal(SIGPIPE, SIG_IGN)
    let args = CommandLine.arguments
    guard args.count == 4, let view = Int(args[3]), views.indices.contains(view) else {
      fputs(
        "Usage: lensfix INPUT OUTPUT_DIRECTORY VIEW (0 front, 1 rear, 2 left, 3 right, 4 grid)\n",
        stderr)
      exit(2)
    }
    let movie = try Movie(URL(fileURLWithPath: args[1]))
    let tune = Tune(view: view)
    print(movie.frames, movie.rate, movie.audio, safeFOV(tune.config))
    let reader = try Reader(movie, at: min(movie.frames - 1, 100))
    guard try reader.next() else { throw Failure("预览读取失败") }
    let lens = try Rectifier(movie, tune, 960)
    lens.apply(reader.data)
    _ = imageRGB(lens.data, 960, 540, 4, 960, 540)
    _ = imageRGB(reader.data, movie.width, movie.height, tune.view, 600, 480)
    print(
      try exportMovie(movie, tune: tune, folder: URL(fileURLWithPath: args[2]), stop: Stop()) {
        v, mode in if Int(v * 1000) % 100 == 0 { print(v, mode) }
      })
  }
}
