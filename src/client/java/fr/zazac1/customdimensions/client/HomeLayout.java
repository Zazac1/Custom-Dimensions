package fr.zazac1.customdimensions.client;

/** Logical Minecraft coordinates shared by drawing, hit areas and guide anchors. */
record HomeLayout(int left, int top, int width, int gap, int titleY) {
    static final int HEIGHT = 28;

    static HomeLayout of(int width, int height) {
        boolean compact = height < 274;
        int gap = compact ? 3 : 8;
        int span = Math.min(260, width - 32);
        int top = height / 2 - (6 * HEIGHT + 5 * gap) / 2 - (compact ? 6 : 0);
        return new HomeLayout(width / 2 - span / 2, top, span, gap, top - (compact ? 16 : 27));
    }

    int rowY(int row) { return top + row * (HEIGHT + gap); }
    int utilitiesY(int height) { return height < 274 ? filesY() : height - 28; }
    int filesY() { return rowY(5) + HEIGHT + 4; }
}
