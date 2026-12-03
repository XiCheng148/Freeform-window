#include "geometry.h"
#include <cassert>
using namespace freeform;
int main() {
    const Rect screen{0, 100, 1200, 2700};
    const Rect start{300, 600, 1100, 2100};
    const auto move = transform(start, screen, 100, 200, Move, 750, 900, 400, true);
    assert(move.frame.l == 400 && move.frame.t == 800 && move.frame.r == 1200);
    const auto snap = transform(start, screen, 1000, 2000, Move, 1190, 2690, 400, true);
    assert(snap.frame.r == 1180 && snap.frame.b == 2680);
    assert(snap.frame.r - snap.frame.l < start.r - start.l);
    const auto grip = transform(start, screen, -200, -200, Left | Top, 100, 400, 400, true);
    assert(grip.frame.l == 100 && grip.frame.t == 400 && grip.frame.r == start.r && grip.frame.b == start.b);
    const auto narrow = transform(start, screen, -900, 0, Right, 200, 900, 400, true);
    assert(narrow.frame.r > narrow.frame.l && narrow.dpi <= move.dpi);
    const auto tiny = transform(start, {12, 20, 140, 180}, 100, 100, Move, 140, 180, 410, true);
    assert(tiny.frame.l >= 12 && tiny.frame.r <= 140 && tiny.frame.t >= 20 && tiny.frame.b <= 180);
    // The frame follows while dragging; only release applies corner snap.
    const Rect landscape{160, 180, 2740, 1190};
    const Rect portraitTask{540, 250, 1140, 950};
    const auto liveCorner = transform(portraitTask, landscape, 2200, 1150, Move, 2730, 1180, 400, false);
    assert(liveCorner.frame.r - liveCorner.frame.l == 600);
    assert(liveCorner.frame.b - liveCorner.frame.t == 700);
    const auto fromEdge = transform(liveCorner.frame, landscape, -29, -14, Move, 2701, 1166, 400, false);
    assert(fromEdge.frame.l == liveCorner.frame.l - 29);
    assert(fromEdge.frame.t == liveCorner.frame.t - 14);
    const auto dropped = transform(liveCorner.frame, landscape, 0, 0, Move, 2730, 1180, 400, true);
    assert(dropped.frame.r == 2720 && dropped.frame.b == 1170);
    assert(dropped.frame.b - dropped.frame.t < liveCorner.frame.b - liveCorner.frame.t);
    // Other axes and the opposite edge remain anchored.
    const auto left = transform(portraitTask, landscape, -45, 60, Left, 0, 0, 400, false);
    assert(left.frame.l == 495 && left.frame.r == 1140 && left.frame.t == 250 && left.frame.b == 950);
    const auto top = transform(portraitTask, landscape, 80, -35, Top, 0, 0, 400, false);
    assert(top.frame.t == 215 && top.frame.b == 950 && top.frame.l == 540 && top.frame.r == 1140);
    // Side drops may extend past the display, while at least 48 dp stay visible.
    const auto outsideLeft = transform(start, screen, -3000, 0, Move, 0, 1200, 400, true);
    assert(outsideLeft.frame.l == -680 && outsideLeft.frame.r == 120);
    assert(outsideLeft.frame.t == start.t && outsideLeft.frame.b == start.b);
    const auto outsideRight = transform(start, screen, 3000, 0, Move, 1200, 1200, 400, true);
    assert(outsideRight.frame.l == 1080 && outsideRight.frame.r == 1880);
    const auto above = transform(start, screen, 0, -5000, Move, 570, 100, 400, true);
    assert(above.frame.t == -1280 && above.frame.b == 220);
    const auto below = transform(start, screen, 0, 5000, Move, 570, 2700, 400, true);
    assert(below.frame.t == 2580 && below.frame.b == 4080);
    const auto resizeClipped = transform(outsideLeft.frame, screen, 40, 80, Right, 140, 1200, 400, true);
    assert(resizeClipped.frame.l == -680 && resizeClipped.frame.r == 160);
    assert(resizeClipped.frame.t == outsideLeft.frame.t && resizeClipped.frame.b == outsideLeft.frame.b);
    // Four diagonal handles change both axes without moving the opposite corner.
    const Rect p{300, 600, 950, 1800};
    const auto nw = transform(p, screen, -45, -50, Left | Top, 0, 0, 400, false).frame;
    const auto ne = transform(p, screen, 45, -50, Right | Top, 0, 0, 400, false).frame;
    const auto sw = transform(p, screen, -45, 50, Left | Bottom, 0, 0, 400, false).frame;
    const auto se = transform(p, screen, 45, 50, Right | Bottom, 0, 0, 400, false).frame;
    assert(nw.l == 255 && nw.t == 550 && nw.r == p.r && nw.b == p.b);
    assert(ne.l == p.l && ne.t == 550 && ne.r == 995 && ne.b == p.b);
    assert(sw.l == 255 && sw.t == p.t && sw.r == p.r && sw.b == 1850);
    assert(se.l == p.l && se.t == p.t && se.r == 995 && se.b == 1850);
}
