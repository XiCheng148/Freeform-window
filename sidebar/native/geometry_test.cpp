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
}
