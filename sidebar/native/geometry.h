#pragma once

namespace freeform {
struct Rect { int l, t, r, b; };
struct Geometry { Rect frame; int dpi; };
enum Grip { Move = 0, Left = 1, Top = 2, Right = 4, Bottom = 8 };

Geometry transform(Rect start, Rect screen, int dx, int dy, int grip,
                   int anchorX, int anchorY, int displayDpi, bool settle);
}
