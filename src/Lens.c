#include "Lens.h"
#ifdef _WIN32
#define _USE_MATH_DEFINES
#include <ppl.h>
#define EACH(n, idx) concurrency::parallel_for(0, (n), [=](int idx)
#define RED 2
#define BLUE 0
#else
#include <dispatch/dispatch.h>
#define EACH(n, idx) dispatch_apply(n, dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^(size_t idx)
#define RED 0
#define BLUE 2
#endif
#include <math.h>
#include <stdlib.h>
typedef struct {
  int offset;
  uint16_t x, y;
} Point;
struct Lens {
  int w, h, ow, oh;
  Point *map;
};
#define RAD (3.14159265358979323846 / 180.)
static inline double clamp(double a, double l, double h) {
  return fmin(fmax(a, l), h);
}
// Camera parameters are in pixels of a 960 x 768 quadrant.
static const double camera[][5] = {{478, 384, 276, 13.5, 0},
                                   {480, 384, 276, 22, 0},
                                   {480, 384, 276, 30, 0},
                                   {480, 384, 276, 30, 0}};
// Reduce the requested angle only when a border crosses the usable image circle
// or the OSD.
static int withinFrame(Settings s, double half) {
  for (int n = 0; n < 4; n++) {
    if (s.view != 4 && s.view != n)
      continue;
    const double *cam = camera[n];
    double pitch = (s.down - cam[3]) * RAD, r = (s.roll + cam[4]) * RAD;
    double cp = cos(pitch), sp = sin(pitch), cr = cos(r), sr = sin(r);
    double ca = cos(s.yaw * RAD), sa = sin(s.yaw * RAD);
    for (int j = 0; j < 4; j++)
      for (int i = 0; i <= 32; i++) {
        double t = i / 16. - 1, side = j % 2 == 0 ? -1 : 1;
        double x = (j < 2 ? t : side) * half,
               y = (j < 2 ? side : t) * half * 9 / 16;
        double X = x * ca + sa, Z = ca - x * sa;
        double Y = y * cp + Z * sp;
        Z = Z * cp - y * sp;
        double rho = sqrt(X * X + Y * Y);
        double a = atan2(rho, Z);
        double k = cam[2] * (1. + (1. - s.strength) * a * a * .35) * a /
                   fmax(rho, 1e-9);

        double v = cam[1] + (X * sr + Y * cr) * k;
        if (v < (n < 2 ? 102 : 43) || v > 670 || rho * k > (n == 1 ? 354 : 385))
          return 0;
      }
  }
  return 1;
}
double safeFOV(Settings s) {
  double angle = s.fov;
  while (angle > 30 && !withinFrame(s, tan(angle * RAD / 2)))
    angle -= 0.5;
  return angle;
}
Lens *makeLens(int w, int h, int ow, int oh, Settings s) {
  Lens *l = (Lens *)calloc(1, sizeof(Lens));
  if (!l)
    return NULL;
  l->w = w;
  l->h = h;
  l->ow = ow;
  l->oh = oh;
  l->map = (Point *)malloc(sizeof(Point) * ow * oh * 5 / 4);
  if (!l->map) {
    free(l);
    return NULL;
  }
  int grid = s.view == 4 ? 2 : 1;
  double half = tan(safeFOV(s) * RAD / 2);
  for (int plane = 0; plane < 2; plane++) {
    int ww = ow >> plane, hh = oh >> plane, sw = w >> plane, sh = h >> plane;
    int cw = ww / grid, ch = hh / grid;
    Point *p = l->map + plane * ow * oh;
    EACH(hh, row) {
          for (int col = 0; col < grid; col++) {
            int n = grid == 2 ? 2 * (row / ch) + col : s.view;
            const double *cam = camera[n];
            double pitch = (s.down - cam[3]) * RAD, r = (s.roll + cam[4]) * RAD;
            double cp = cos(pitch), sp = sin(pitch), cr = cos(r), sr = sin(r);
            double ca = cos(s.yaw * RAD), sa = sin(s.yaw * RAD);
            double y = (2. * (row % ch + .5) - ch) / cw * half;
            for (int i = 0; i < cw; i++) {
              double x = (2. * (i + .5) / cw - 1) * half;
              double X = x * ca + sa, Z = ca - x * sa;
              double Y = y * cp + Z * sp;
              Z = Z * cp - y * sp;
              double rho = sqrt(X * X + Y * Y);
              double a = atan2(rho, Z);
              double k = cam[2] * (1. + (1. - s.strength) * a * a * .35) * a /
                         fmax(rho, 1e-9);
              double u = (cam[0] + (X * cr - Y * sr) * k) * sw / 1920. - .5;
              double v = (cam[1] + (X * sr + Y * cr) * k) * sh / 1536. - .5;
              u = clamp(u, 0, sw / 2 - 1.001);
              v = clamp(v, 0, sh / 2 - 1.001);
              Point coord = {
                  ((n / 2) * sh / 2 + (int)v) * sw + (n % 2) * sw / 2 + (int)u,
                  (uint16_t)((u - (int)u) * 256 + .5),
                  (uint16_t)((v - (int)v) * 256 + .5)};
              p[row * ww + col * cw + i] = coord;
            }
          }
        });
  }
  return l;
}
void releaseLens(Lens *l) {
  if (l) {
    free(l->map);
    free(l);
  }
}
static inline int sample(const uint8_t *b, int stride, Point m) {
  const uint8_t *a = b + m.offset;
  int x = m.x, y = m.y;
  int top = a[0] * (256 - x) + a[1] * x,
      bot = a[stride] * (256 - x) + a[stride + 1] * x;
  return (top * (256 - y) + bot * y + 32768) >> 16;
}
void transformFrame(Lens *l, const uint8_t *src, uint8_t *dst) {
  int in = l->w * l->h, out = l->ow * l->oh;
  EACH(24, job) {
        if (job < 16) {
          for (int i = out * job / 16; i < out * (job + 1) / 16; i++)
            dst[i] = sample(src, l->w, l->map[i]);
        } else {
          for (int i = out * (job - 16) / 32; i < out * (job - 15) / 32; i++) {
            Point m = l->map[out + i];
            dst[out + i] = sample(src + in, l->w / 2, m);
            dst[out + out / 4 + i] = sample(src + in + in / 4, l->w / 2, m);
          }
        }
      });
}
void renderRGB(const uint8_t *src, int w, int h, int view, uint8_t *pixels,
               int dw, int dh) {
  int x0 = view == 4 ? 0 : (view % 2) * w / 2,
      y0 = view == 4 ? 0 : (view / 2) * h / 2;
  int sw = view == 4 ? w : w / 2, sh = view == 4 ? h : h / 2;
  EACH(dh, j) {
                   int y = y0 + j * sh / dh;
                   for (int i = 0; i < dw; i++) {
                     int x = x0 + i * sw / dw;
                     int c = w * h + (y / 2) * (w / 2) + x / 2;
                     int Y = 298 * (src[y * w + x] - 16) + 128,
                         U = src[c] - 128, V = src[c + w * h / 4] - 128;
                     uint8_t *p = pixels + 4 * (dw * j + i);
                     p[RED] = clamp((Y + 409 * V) >> 8, 0, 255);
                     p[1] = clamp((Y - 100 * U - 208 * V) >> 8, 0, 255);
                     p[BLUE] = clamp((Y + 516 * U) >> 8, 0, 255);
                     p[3] = 255;
                   }
                 });
}
