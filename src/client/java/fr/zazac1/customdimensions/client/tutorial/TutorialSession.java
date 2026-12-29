package fr.zazac1.customdimensions.client.tutorial;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Owned by one client flow. No registration, I/O or global state.
 * A is the host's immutable action result. Validators must be side-effect free.
 */
public final class TutorialSession<A> {
    public record Step<A>(String id, String target, Predicate<? super A> accepts) {
        public Step {
            checkId(id);
            Objects.requireNonNull(target); // Empty means a hint without a target.
            Objects.requireNonNull(accepts);
        }
    }

    /** A view is also a one-use token. Keep it with the UI or asynchronous operation it describes. */
    public record View<A>(int completed, int total, Optional<Step<A>> current) {
        public boolean done() { return current.isEmpty(); }
    }

    /** Stable identifiers only. An empty nextStep means the last action succeeded. */
    public record Progress(String tutorial, int version, String nextStep) {
        public Progress {
            checkId(tutorial);
            if (version < 1) throw new IllegalArgumentException("Expected a positive tutorial version");
            if (!nextStep.isEmpty()) checkId(nextStep);
        }
    }

    public enum Result { REJECTED, STALE, ADVANCED, COMPLETED }

    private final String tutorial;
    private final int version;
    private final List<Step<A>> steps;
    private View<A> view;

    public TutorialSession(String tutorial, int version, List<Step<A>> steps) {
        checkId(tutorial);
        if (version < 1 || steps.isEmpty()) throw new IllegalArgumentException("Invalid tutorial definition");
        this.tutorial = tutorial;
        this.version = version;
        this.steps = List.copyOf(steps);
        var ids = new HashSet<String>();
        for (Step<A> step : this.steps)
            if (!ids.add(step.id())) throw new IllegalArgumentException("Duplicate step: " + step.id());
        restart();
    }

    private static void checkId(String id) {
        if (id == null || !id.matches("[a-z0-9][a-z0-9_.-]{0,95}"))
            throw new IllegalArgumentException("Invalid tutorial or step identifier");
    }

    private void seek(int index) {
        view = new View<>(index, steps.size(),
                index == steps.size() ? Optional.empty() : Optional.of(steps.get(index)));
    }

    public View<A> view() { return view; }
    public void restart() { seek(0); }

    /** Reject delayed callbacks even after restart or restoring the same step. */
    public Result submit(View<A> expected, A action) {
        if (view != expected || view.done()) return Result.STALE;
        if (action == null || !view.current().orElseThrow().accepts().test(action)) return Result.REJECTED;
        seek(view.completed() + 1);
        return view.done() ? Result.COMPLETED : Result.ADVANCED;
    }

    public Progress checkpoint() {
        return new Progress(tutorial, version, view.current().map(Step::id).orElse(""));
    }

    /** An incompatible snapshot leaves the current session untouched. No implicit migration. */
    public boolean restore(Progress progress) {
        if (!tutorial.equals(progress.tutorial()) || version != progress.version()) return false;
        if (progress.nextStep().isEmpty()) {
            seek(steps.size());
            return true;
        }
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).id().equals(progress.nextStep())) {
                seek(i);
                return true;
            }
        }
        return false;
    }
}
