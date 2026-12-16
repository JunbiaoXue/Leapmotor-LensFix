#pragma once
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
typedef struct {
  int view;
  double fov, strength, yaw, down, roll;
} Settings;
typedef struct Lens Lens;
Lens *makeLens(int width, int height, int outWidth, int outHeight,
               Settings settings);
void releaseLens(Lens *lens);
void transformFrame(Lens *lens, const uint8_t *src, uint8_t *dst);
void renderRGB(const uint8_t *src, int w, int h, int view, uint8_t *pixels,
               int dw, int dh);
double safeFOV(Settings s);
#ifdef __cplusplus
}
#endif
