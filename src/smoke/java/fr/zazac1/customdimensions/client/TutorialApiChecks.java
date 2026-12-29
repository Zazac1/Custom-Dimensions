package fr.zazac1.customdimensions.client;

import com.google.gson.Gson;
import fr.zazac1.customdimensions.client.tutorial.TutorialOverlay;
import fr.zazac1.customdimensions.client.tutorial.TutorialSession;
import fr.zazac1.customdimensions.client.tutorial.TutorialSession.Progress;
import fr.zazac1.customdimensions.client.tutorial.TutorialSession.Result;
import fr.zazac1.customdimensions.client.tutorial.TutorialSession.Step;
import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/** Test-only synthetic host. No world, player, project, preference or real editor action. */
final class TutorialApiChecks extends Screen {
    private record Signal(int channel, boolean success) {}
    private static Step<Signal> step(String id, int channel) {
        return new Step<>(id, id, result -> result.channel() == channel && result.success());
    }
    private static TutorialSession<Signal> fixture() {
        return new TutorialSession<>("fixture", 1, List.of(step("a", 1), step("b", 2), step("missing", 3)));
    }
    private final TutorialSession<Signal> session = fixture();
    private TutorialOverlay.Layout last;
    private Button a, b;

    TutorialApiChecks() { super(Component.literal("API fixture")); }

    private static void require(boolean value, String error) {
        if (!value) throw new AssertionError(error);
    }

    void verifySession(List<String> checks) {
        try {
            new TutorialSession<>("fixture", 1, List.of(step("a", 1), step("a", 2)));
            throw new AssertionError("Duplicate ID allowed");
        } catch (IllegalArgumentException expected) { checks.add("duplicate-id-rejected"); }
        var model = fixture();
        var initial = model.view();
        require(model.submit(initial, new Signal(2, true)) == Result.REJECTED, "Wrong event accepted");
        require(model.submit(initial, new Signal(1, false)) == Result.REJECTED, "Failed action accepted");
        require(model.view() == initial, "Rejection changed progress");
        require(model.submit(initial, new Signal(1, true)) == Result.ADVANCED, "Valid action rejected");
        require(model.submit(initial, new Signal(2, true)) == Result.STALE, "Stale action accepted");
        checks.add("action-result-and-stale-callback");
        var gson = new Gson();
        String encoded = gson.toJson(model.checkpoint());
        var other = fixture();
        require(other.restore(gson.fromJson(encoded, Progress.class)), "Snapshot rejected");
        var second = other.view();
        require(second.completed() == 1 && second.total() == 3 && second.current().orElseThrow().id().equals("b"), "Resume failed");
        require(other.submit(model.view(), new Signal(2, true)) == Result.STALE, "Foreign token accepted");
        for (Progress bad : List.of(new Progress("other",1,"a"), new Progress("fixture",2,"a"),
                new Progress("fixture",1,"removed"))) {
            require(!other.restore(bad) && other.view() == second, "Incompatible progress mutated session");
        }
        checks.add("progress-roundtrip-and-incompatible-snapshots");
        other.restart();
        require(other.view().completed() == 0 && other.submit(second,new Signal(2,true)) == Result.STALE, "Restart kept token");
        require(other.restore(model.checkpoint()) && other.submit(second,new Signal(2,true)) == Result.STALE, "Resume kept old token");
        require(session.view().completed() == 0, "Session state leaked");
        checks.add("independent-sessions-and-restart");
    }

    @Override protected void init() {
        var rendered = session.view();
        a = addRenderableWidget(Button.builder(Component.literal("A"), ignored -> session.submit(rendered, new Signal(1,true)))
                .bounds(10, height - 30, 60, 20).build());
        b = addRenderableWidget(Button.builder(Component.literal("B"), ignored -> session.submit(rendered, new Signal(2,true)))
                .bounds(width - 70, 10, 60, 20).build());
        addRenderableOnly((g, mx, my, delta) -> last = TutorialOverlay.draw(g, font, width, height, session.view(),
                id -> switch (id) { case "a" -> a; case "b" -> b; default -> null; },
                Component.literal("Fixture / " + session.view().completed())));
    }

    private void activate(Button widget) {
        widget.onPress(new InputWithModifiers() {
            public int input() { return 0; }
            public int modifiers() { return 0; }
        });
        rebuildWidgets();
    }

    private void verifyFocus(Button button, boolean above) {
        var box = last.focus().orElseThrow();
        var hint = last.hint().orElseThrow();
        require(box.x() <= button.getX() && box.y() <= button.getY() && box.right() >= button.getRight()
                && box.bottom() >= button.getBottom(), "Wrong focus bounds");
        require(hint.x() >= 0 && hint.y() >= 0 && hint.right() <= width && hint.bottom() <= height, "Hint clipped");
        require(above ? hint.bottom() <= box.y() : hint.y() >= box.bottom(), "Hint covers target");
    }

    void verifyFirst() {
        verifyFocus(a, true);
        activate(a);
        require(session.view().completed() == 1, "A did not advance");
    }
    void verifySecond() {
        verifyFocus(b, false);
        activate(b);
        require(session.view().completed() == 2, "B did not advance");
    }
    void verifyFallback() {
        require(last.focus().isEmpty() && last.hint().isPresent(), "Missing target fallback failed");
        var hint = last.hint().orElseThrow();
        for (var widget : List.of(a, b)) {
            require(hint.right() <= widget.getX() || hint.x() >= widget.getRight()
                    || hint.bottom() <= widget.getY() || hint.y() >= widget.getBottom(), "Fallback obscures a fixture control");
        }
        require(session.submit(session.view(), new Signal(3,true)) == Result.COMPLETED, "Final signal rejected");
    }
    void verifyDone() {
        require(last.focus().isEmpty() && last.hint().isEmpty(), "Overlay still present after completion");
        require(session.submit(session.view(), new Signal(3,true)) == Result.STALE, "Completed twice");
        var restored = fixture();
        require(restored.restore(session.checkpoint()) && restored.view().done(), "Lost completion on resume");
    }
}
