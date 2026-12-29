package fr.zazac1.customdimensions.client;

/** Geometry independent of the client, including odd widths and the compact breakpoint. */
public final class HomeLayoutChecks {
    public static void main(String[] args) {
        int cases = 0;
        for (int w : new int[]{320,321,360,479,480,539,540,640,854,960,1920}) {
            for (int h = 240; h <= 1080; h++) {
                var layout = HomeLayout.of(w, h);
                int top = h / 2 - (h < 274 ? 97 : 104);
                check(layout.width() == 260 && layout.left() == w / 2 - 130);
                check(layout.titleY() == top - (h < 274 ? 16 : 27) && layout.titleY() >= 0);
                for (int row = 0; row < 6; row++) {
                    check(layout.rowY(row) == top + row * (h < 274 ? 31 : 36));
                }
                check(layout.filesY() == layout.rowY(5) + 32 && layout.filesY() + 20 <= h);
                check(layout.utilitiesY(h) == (h < 274 ? layout.filesY() : h - 28));
                check(layout.rowY(5) + 28 <= layout.utilitiesY(h));
                check(w / 2 + 104 <= w - 52);
                cases++;
            }
        }
        System.out.println("PASS HomeLayout: " + cases + " viewport cases");
    }

    private static void check(boolean valid) {
        if (!valid) throw new AssertionError("Home geometry");
    }
}
