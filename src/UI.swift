import Darwin
import SwiftUI

private let mint = Color(red: 0.20, green: 0.83, blue: 0.71)
private let panel = Color(red: 0.115, green: 0.13, blue: 0.15)
private let base = Color(red: 0.068, green: 0.076, blue: 0.092)
private func clock(_ seconds: Double) -> String {
  String(format: "%02d:%02d", Int(seconds) / 60, Int(seconds) % 60)
}
struct Adjust: View {
  let name: String
  @Binding var value: Double
  let limits: ClosedRange<Double>
  var unit = "°"
  var body: some View {
    VStack(spacing: 3) {
      HStack {
        Text(name)
        Spacer()
        Text("\(Int(value))" + unit).monospacedDigit().foregroundStyle(mint)
      }
      Slider(value: $value, in: limits, step: 1).controlSize(.small).accessibilityLabel(name)
    }
  }
}
struct Options: View {
  @ObservedObject var s: Session
  var body: some View {
    VStack(alignment: .leading, spacing: 16) {
      HStack {
        Label("镜头设置", systemImage: "camera.aperture").font(.headline)
        Spacer()
        Button("重置") { s.preset(96) }.buttonStyle(.plain).foregroundStyle(mint)
      }
      Picker("摄像头", selection: $s.tune.view) {
        ForEach(views.indices, id: \.self) { i in Text(views[i]).tag(i) }
      }.labelsHidden().pickerStyle(.segmented)
      Divider()
      Text("透视预设").font(.headline)
      HStack(spacing: 7) {
        ForEach([114, 96, 78], id: \.self) { n in
          let on = s.tune.fov == Double(n)
          Button {
            s.preset(Double(n))
          } label: {
            VStack(spacing: 6) {
              Image(
                systemName: n == 114
                  ? "pano" : (n == 96 ? "rectangle.center.inset.filled" : "viewfinder")
              )
              .font(.system(size: 18)).frame(height: 21)
              Text(n == 114 ? "广角" : (n == 96 ? "均衡" : "标准"))
            }
            .frame(maxWidth: .infinity).padding(.vertical, 10)
            .background(
              on ? mint.opacity(0.14) : Color.white.opacity(0.05),
              in: RoundedRectangle(cornerRadius: 9)
            )
            .overlay(RoundedRectangle(cornerRadius: 9).stroke(on ? mint : .clear))
            .foregroundStyle(on ? mint : Color.white)
          }.buttonStyle(.plain)
        }
      }
      Adjust(name: "水平视野", value: $s.tune.fov, limits: 65...122)
      Adjust(name: "矫正强度", value: $s.tune.strength, limits: 80...116, unit: "%")
      Adjust(name: "左右取景", value: $s.tune.yaw, limits: -22...22)
      Adjust(name: "俯仰角", value: $s.tune.down, limits: -10...18)
      Adjust(name: "水平校正", value: $s.tune.roll, limits: -8...8)
      let actual = safeFOV(s.tune.config)
      Text(actual < s.tune.fov ? "为避开黑边，视野已收窄至 \(Int(actual))°" : "自动避开黑边 · 参数自动保存")
        .font(.caption).foregroundStyle(.secondary)
      Spacer(minLength: 0)
      Divider()
      Text("MP4   /   H.264   ·   \(s.tune.width) × \(s.tune.width*9/16)").font(.callout)
        .monospacedDigit()
      Text("保留原帧率，边缘叠字可能被裁掉。").font(.caption).foregroundStyle(.secondary)
    }.padding(20).frame(width: 294).background(panel)
  }
}
struct Screen: View {
  let picture: CGImage
  let name: String
  var body: some View {
    ZStack(alignment: .topLeading) {
      Image(decorative: picture, scale: 1).resizable().aspectRatio(contentMode: .fit).frame(
        maxWidth: .infinity, maxHeight: .infinity)
      Text(name).font(.caption.weight(.medium)).foregroundColor(.white)
        .padding(.horizontal, 9).padding(.vertical, 5).background(
          .black.opacity(0.62), in: Capsule()
        ).padding(12)
    }.background(Color.black).clipShape(RoundedRectangle(cornerRadius: 12))
  }
}
struct Studio: View {
  @StateObject var s = Session()
  var header: some View {
    HStack(spacing: 9) {
      Image(nsImage: NSApp.applicationIconImage).resizable().interpolation(.high).frame(
        width: 42, height: 42)
      Text("零跑镜头矫正").font(.system(size: 17, weight: .semibold))
      Spacer()
      Label("仅本机处理", systemImage: "lock").font(.callout).foregroundStyle(.secondary)
      Button {
        s.choose()
      } label: {
        Label("导入录像", systemImage: "plus")
      }.keyboardShortcut("o").controlSize(.large)
    }.padding(.horizontal, 22).frame(height: 62).background(panel)
  }
  var selector: some View {
    HStack(spacing: 12) {
      Menu {
        ForEach(s.clips, id: \.self) { url in
          Button {
            s.select(url)
          } label: {
            if s.selected == url {
              Label(url.lastPathComponent, systemImage: "checkmark")
            } else {
              Text(url.lastPathComponent)
            }
          }
        }
        Divider()
        Button("清空列表") { s.clear() }
      } label: {
        Text(s.selected?.lastPathComponent ?? "未选择录像").lineLimit(1).truncationMode(.middle)
      }.disabled(s.clips.isEmpty).frame(maxWidth: 360)
      Text("\(s.clips.count) 段").foregroundStyle(.secondary)
      Spacer()
      Toggle("原片对比", isOn: $s.compare).toggleStyle(.switch).controlSize(.small)
    }
  }
  @ViewBuilder var screen: some View {
    if !s.previewError.isEmpty {
      Text(s.previewError).foregroundStyle(.orange).padding().frame(
        maxWidth: .infinity, maxHeight: .infinity)
    } else if let p = s.preview {
      HStack(spacing: 8) {
        if s.compare, let original = p.original { Screen(picture: original, name: "原片") }
        Screen(picture: p.fixed, name: "矫正后  ·  " + views[s.tune.view])
      }
    } else if s.loading || s.movie != nil {
      VStack(spacing: 15) {
        ProgressView()
        Text("正在准备预览…")
      }.frame(maxWidth: .infinity, maxHeight: .infinity)
    } else {
      VStack(spacing: 16) {
        Image(systemName: "film.stack").font(.system(size: 44)).foregroundStyle(mint)
        Text("拖入零跑录像或文件夹").font(.title2.weight(.semibold))
        Text("支持 H.264、MP4、MOV 四路拼图录像").foregroundStyle(.secondary)
        Button("选择录像") { s.choose() }.controlSize(.large)
      }.frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(panel, in: RoundedRectangle(cornerRadius: 12))
    }
  }
  var controls: some View {
    VStack(spacing: 12) {
      HStack(spacing: 12) {
        Button {
          s.toggle()
        } label: {
          Image(systemName: s.playing ? "pause.fill" : "play.fill").font(.title3)
            .frame(width: 32, height: 32).background(mint, in: Circle()).foregroundColor(.black)
        }.buttonStyle(.plain).keyboardShortcut(.space, modifiers: []).help("播放或暂停")
        let rate = s.movie?.fps ?? 25
        Text(clock(s.frame / rate)).monospacedDigit()
        Slider(
          value: Binding(get: { s.frame }, set: { s.seek($0) }),
          in: 0...Double(max(1, (s.movie?.frames ?? 2) - 1))
        ).accessibilityLabel("进度")
        Text(clock(s.movie?.duration ?? 0)).foregroundStyle(.secondary).monospacedDigit()
      }
      HStack {
        if let m = s.movie {
          Text(
            "\(m.width) × \(m.height)  ·  " + String(format: "%g fps", m.fps)
              + (m.audio ? "  ·  预览静音" : "  ·  无音轨"))
          Spacer()
          Text("第 \(Int(s.frame)+1) / \(m.frames) 帧")
          Button {
            s.seek(s.frame - 1)
          } label: {
            Image(systemName: "backward.frame.fill")
          }.help("上一帧")
          Button {
            s.seek(s.frame + 1)
          } label: {
            Image(systemName: "forward.frame.fill")
          }.help("下一帧")
        }
      }.font(.caption).foregroundStyle(.secondary)
    }.disabled(s.movie == nil)
  }
  var footer: some View {
    HStack(spacing: 14) {
      if s.busy {
        Text(s.status).monospacedDigit()
        ProgressView(value: s.progress).progressViewStyle(.linear)
        Button("取消导出") { s.job.cancel() }
      } else {
        if !s.status.isEmpty { Text(s.status) }
        if !s.saved.isEmpty {
          Button("在访达中显示") { NSWorkspace.shared.activateFileViewerSelecting(s.saved) }
        }
        Spacer()
        Button("导出全部 (\(s.clips.count))") { s.save(true) }.disabled(s.clips.isEmpty)
        Button {
          s.save(false)
        } label: {
          Label("导出当前视频", systemImage: "square.and.arrow.up").fontWeight(.semibold).foregroundStyle(
            .black
          ).padding(.horizontal, 14).frame(height: 32).background(mint, in: Capsule())
        }.buttonStyle(.plain).disabled(s.movie == nil).opacity(s.movie == nil ? 0.5 : 1)
      }
    }.controlSize(.large).padding(.horizontal, 22).frame(height: 68).background(panel)
  }
  var body: some View {
    VStack(spacing: 0) {
      header.disabled(s.busy)
      Divider()
      HStack(spacing: 0) {
        VStack(spacing: 16) {
          selector
          screen
          controls
        }.padding(20)
        Divider()
        Options(s: s)
      }.disabled(s.busy)
      Divider()
      footer
    }.frame(minWidth: 990, minHeight: 750).background(base).preferredColorScheme(.dark).tint(mint)
      .overlay(
        RoundedRectangle(cornerRadius: 12).stroke(s.targeted ? mint : .clear, lineWidth: 4)
          .allowsHitTesting(false)
      )
      .dropDestination(for: URL.self) { urls, _ in
        guard !s.busy else { return false }
        s.add(urls)
        return true
      } isTargeted: {
        s.targeted = $0
      }
      .onAppear { s.autoLoad() }
      .onDisappear {
        s.playback.cancel()
        s.job.cancel()
      }
      .alert(
        "处理提示",
        isPresented: Binding(get: { !s.problem.isEmpty }, set: { if !$0 { s.problem = "" } })
      ) {
        Button("知道了") { s.problem = "" }
      } message: {
        Text(s.problem)
      }
  }
}
@main struct LensFixApp: App {
  init() { signal(SIGPIPE, SIG_IGN) }
  var body: some Scene {
    Window("零跑镜头矫正", id: "main") { Studio() }.defaultSize(width: 1160, height: 780)
  }
}
