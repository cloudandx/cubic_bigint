package org.cloudandx.cubic_bigint.worldgen.config;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Snapshot-based undo/redo history stack for mutable worldgen settings objects.
 *
 * <p>Every stored and returned snapshot is cloned via the supplied copier so callers
 * cannot corrupt earlier history entries through subsequent edits.
 */
public final class SettingsHistory<T> {
	public static final int MAX_HISTORY = 64;

	private final UnaryOperator<T> copier;
	private final int maxEntries;
	private final T openedSnapshot;
	private final T factoryDefaults;
	private final Deque<T> undoStack = new ArrayDeque<>();
	private final Deque<T> redoStack = new ArrayDeque<>();
	private T current;

	public SettingsHistory(T initialOpened, T factoryDefaults, UnaryOperator<T> copier) {
		this(initialOpened, factoryDefaults, copier, MAX_HISTORY);
	}

	public SettingsHistory(T initialOpened, T factoryDefaults, UnaryOperator<T> copier, int maxEntries) {
		if (maxEntries < 1) {
			throw new IllegalArgumentException("maxEntries must be >= 1, got " + maxEntries);
		}
		this.copier = Objects.requireNonNull(copier, "copier");
		this.maxEntries = maxEntries;
		this.openedSnapshot = copyOf(Objects.requireNonNull(initialOpened, "initialOpened"));
		this.factoryDefaults = copyOf(Objects.requireNonNull(factoryDefaults, "factoryDefaults"));
		this.current = copyOf(this.openedSnapshot);
	}

	/** Returns a defensive copy of the current settings snapshot. */
	public T current() {
		return copyOf(this.current);
	}

	/** Returns a defensive copy of the snapshot captured when the screen was opened. */
	public T openedSnapshot() {
		return copyOf(this.openedSnapshot);
	}

	/** Returns a defensive copy of the factory defaults snapshot. */
	public T factoryDefaults() {
		return copyOf(this.factoryDefaults);
	}

	/**
	 * Records a new state if it differs from the current snapshot.
	 * Clears the redo stack and caps the undo stack at {@link #MAX_HISTORY}.
	 *
	 * @return {@code true} if a change was recorded, {@code false} if {@code next} equals current
	 */
	public boolean recordChange(T next) {
		T snapshot = copyOf(Objects.requireNonNull(next, "next"));
		if (Objects.equals(this.current, snapshot)) {
			return false;
		}
		pushUndo(this.current);
		this.current = snapshot;
		this.redoStack.clear();
		return true;
	}

	public boolean canUndo() {
		return !this.undoStack.isEmpty();
	}

	public boolean canRedo() {
		return !this.redoStack.isEmpty();
	}

	/** Steps backward one snapshot if possible and returns the active snapshot. */
	public T undo() {
		if (this.undoStack.isEmpty()) {
			return copyOf(this.current);
		}
		this.redoStack.addLast(this.current);
		this.current = this.undoStack.removeLast();
		return copyOf(this.current);
	}

	/** Steps forward one snapshot if possible and returns the active snapshot. */
	public T redo() {
		if (this.redoStack.isEmpty()) {
			return copyOf(this.current);
		}
		pushUndo(this.current);
		this.current = this.redoStack.removeLast();
		return copyOf(this.current);
	}

	/**
	 * Reverts to the snapshot captured when editing began, pushing the current state
	 * onto the undo stack so the revert itself can be undone.
	 */
	public T revertToOpened() {
		recordChange(this.openedSnapshot);
		return copyOf(this.current);
	}

	/**
	 * Resets to factory defaults, pushing the current state onto the undo stack
	 * so the reset itself can be undone.
	 */
	public T resetToDefaults() {
		recordChange(this.factoryDefaults);
		return copyOf(this.current);
	}

	/** Returns {@code true} when current settings differ from the opened snapshot. */
	public boolean hasUnsavedChanges() {
		return !Objects.equals(this.current, this.openedSnapshot);
	}

	/** Returns {@code true} when current settings differ from factory defaults. */
	public boolean differsFromDefaults() {
		return !Objects.equals(this.current, this.factoryDefaults);
	}

	public int undoCount() {
		return this.undoStack.size();
	}

	public int redoCount() {
		return this.redoStack.size();
	}

	private void pushUndo(T snapshot) {
		this.undoStack.addLast(snapshot);
		while (this.undoStack.size() > this.maxEntries) {
			this.undoStack.removeFirst();
		}
	}

	private T copyOf(T value) {
		return Objects.requireNonNull(this.copier.apply(value), "copier returned null");
	}
}
