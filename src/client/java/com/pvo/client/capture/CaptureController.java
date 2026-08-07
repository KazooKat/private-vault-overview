package com.pvo.client.capture;

import java.util.OptionalInt;

/**
 * Tracks the short window between the player sending a configured vault command and the
 * server opening the container screen that answers it, so the screen's contents can be
 * attributed to the right vault entry.
 *
 * <p>Pure state machine over {@code IDLE -> ARMED -> BOUND}. Deliberately free of
 * Minecraft types so it can be unit tested on a bare JVM; the event glue that drives it
 * (chat send, screen open, screen close, client tick) lives elsewhere.
 *
 * <p>Not thread safe: every caller runs on the client thread.
 */
public final class CaptureController {
	/**
	 * How long an arm survives without a bind -- 100 ticks, i.e. five seconds at the
	 * normal 20 ticks per second. Long enough to cover a laggy server round trip, short
	 * enough that an unanswered command does not attribute some later, unrelated screen.
	 */
	public static final int ARM_TIMEOUT_TICKS = 100;

	private enum State {
		/** Nothing pending: screens that open now belong to nobody. */
		IDLE,
		/** A vault command was sent; the next container screen to open is ours. */
		ARMED,
		/** A screen was claimed and is still open. */
		BOUND
	}

	private State state = State.IDLE;
	private int entryId;
	private int ticksLeft;

	/**
	 * Arms capture for {@code entryId}: the next container screen to open is attributed
	 * to that entry. Restarts the timeout, and the last call wins -- a second vault
	 * command sent before the first was answered replaces it rather than queueing.
	 *
	 * <p>Arming is unconditional, including while bound. That case is not reachable in
	 * normal play (chat cannot be sent with a container screen open, and closing it
	 * releases first), so treating it as "start over" costs nothing real and keeps a
	 * missed {@link #release()} -- a disconnect mid-screen, say -- from wedging the
	 * controller in {@code BOUND} forever with no way back.
	 */
	public void arm(int entryId) {
		this.state = State.ARMED;
		this.entryId = entryId;
		this.ticksLeft = ARM_TIMEOUT_TICKS;
	}

	/**
	 * Advances the arm timeout by one client tick; call once per tick. An arm that goes
	 * {@link #ARM_TIMEOUT_TICKS} ticks without a bind expires silently, back to idle.
	 *
	 * <p>Does nothing while idle or bound: an open screen stays bound however long the
	 * player leaves it open.
	 */
	public void tick() {
		if (state == State.ARMED && --ticksLeft <= 0) {
			state = State.IDLE;
		}
	}

	/**
	 * Claims the container screen that just opened. If armed, consumes the arm and binds
	 * to it; otherwise nothing is pending and the screen is left alone.
	 *
	 * <p>Only one capture runs at a time, so a further call while already bound returns
	 * empty rather than stealing the binding -- a screen the server opens on its own
	 * while a vault screen is up must not inherit the entry.
	 *
	 * @return the entry id now bound, or empty if nothing was armed
	 */
	public OptionalInt bind() {
		if (state != State.ARMED) {
			return OptionalInt.empty();
		}

		state = State.BOUND;
		return OptionalInt.of(entryId);
	}

	/** @return the entry id of the currently bound screen, or empty when idle or merely armed */
	public OptionalInt boundEntry() {
		return state == State.BOUND ? OptionalInt.of(entryId) : OptionalInt.empty();
	}

	/**
	 * Ends the current capture, back to idle. Call when the bound screen closes.
	 *
	 * <p>Only a binding is released; a pending arm is left alone. Screen-close events do
	 * not distinguish which screen closed, and the chat screen closes the instant the
	 * command is sent -- disarming here would cancel every capture before its screen ever
	 * arrived. An arm nobody binds expires on its own via {@link #tick()}.
	 */
	public void release() {
		if (state == State.BOUND) {
			state = State.IDLE;
		}
	}
}
