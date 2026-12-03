#include "geometry.h"
#include <algorithm>
#include <cmath>

namespace freeform {
Geometry transform(Rect start, Rect screen, int dx, int dy, int grip,
                   int x, int y, int dpi, bool settle) {
    const auto clamp = [](int value, int low, int high) {
        return std::clamp(value, low, std::max(low, high));
    };
    const int sw = std::max(1, screen.r - screen.l);
    const int sh = std::max(1, screen.b - screen.t);
    const int base = clamp(dpi, 120, 1280);
    const auto dp = [base](int n) { return n * base / 160; };
    const int mw = std::min(sw, dp(168));
    const int mh = std::min(sh, dp(180));
    const int sw0 = clamp(start.r - start.l, mw, sw);
    const int sh0 = clamp(start.b - start.t, mh, sh);
    // Leave a recoverable strip visible without pinning the entire frame to the display.
    const int keepW = std::min(sw, dp(48));
    const int keepH = std::min(sh, dp(48));
    const int sl = clamp(start.l, screen.l + keepW - sw0, screen.r - keepW);
    const int st = clamp(start.t, screen.t + keepH - sh0, screen.b - keepH);
    Rect out{sl, st, sl + sw0, st + sh0};
    if (grip == Move) {
        const int gap = dp(28);
        const bool left = x <= screen.l + gap;
        const bool right = x >= screen.r - gap;
        const bool top = y <= screen.t + gap;
        const bool bottom = y >= screen.b - gap;
        if (settle && (left || right) && (top || bottom)) {
            const int margin = dp(8);
            const int w = clamp(sw / 2 - margin, mw, sw0);
            const int h = clamp(sh / 2 - margin, mh, sh0);
            const int l = clamp(left ? screen.l + margin : screen.r - w - margin, screen.l, screen.r - w);
            const int t = clamp(top ? screen.t + margin : screen.b - h - margin, screen.t, screen.b - h);
            out = {l, t, l + w, t + h};
        } else {
            out.l = clamp(sl + dx, screen.l + keepW - sw0, screen.r - keepW);
            out.t = clamp(st + dy, screen.t + keepH - sh0, screen.b - keepH);
            out.r = out.l + sw0;
            out.b = out.t + sh0;
        }
    } else {
        if (grip & Left) out.l = clamp(sl + dx, out.r - sw, std::min(out.r - mw, screen.r - keepW));
        if (grip & Right) out.r = clamp(out.r + dx, std::max(out.l + mw, screen.l + keepW), out.l + sw);
        if (grip & Top) out.t = clamp(st + dy, out.b - sh, std::min(out.b - mh, screen.b - keepH));
        if (grip & Bottom) out.b = clamp(out.b + dy, std::max(out.t + mh, screen.t + keepH), out.t + sh);
    }
    // Fit a narrow window without also making wide windows' content needlessly small.
    const int target = clamp((out.r - out.l) * 160 / 360, std::max(120, base * 55 / 100), base);
    const int density = std::min(base, ((target + 4) / 8) * 8);
    return {out, density};
}
}
