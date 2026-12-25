package com.nuvio.app.features.player

import android.view.MotionEvent

/** Applies [PalmGuard] to the touches of a window. */
internal class PalmGuardTouches {
    private val guard = PalmGuard()
    private var touchStart = 0L

    /** Sends [event] to [dispatch] without the fingers that only hold the device. */
    fun filter(event: MotionEvent, width: Int, density: Float, dispatch: (MotionEvent) -> Boolean): Boolean {
        val kind = when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> PalmGuard.Kind.Down
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> PalmGuard.Kind.Up
            MotionEvent.ACTION_MOVE -> PalmGuard.Kind.Move
            MotionEvent.ACTION_CANCEL -> PalmGuard.Kind.Cancel
            else -> return dispatch(event)
        }
        val fingers = List(event.pointerCount) { PalmGuard.Finger(event.getPointerId(it), event.getX(it), event.getY(it)) }
        val changedId = event.getPointerId(event.actionIndex)
        val verdict = guard.onTouch(
            kind = kind,
            changedId = changedId,
            fingers = fingers,
            timeMs = event.eventTime,
            width = width.toFloat(),
            edge = if (PalmGuard.active) PalmGuard.Edge.value * density else 0f,
            slop = PalmGuard.Slop.value * density,
        )
        return when (verdict) {
            PalmGuard.Verdict.Unchanged -> dispatch(event)
            PalmGuard.Verdict.Swallowed -> true
            is PalmGuard.Verdict.Rewritten -> {
                if (verdict.cancelFirst) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    dispatch(cancel)
                    cancel.recycle()
                }
                val kept = event.keeping(verdict.keep, kind, changedId)
                val handled = dispatch(kept)
                kept.recycle()
                handled
            }
        }
    }

    private fun MotionEvent.keeping(keep: Set<Int>, kind: PalmGuard.Kind, changedId: Int): MotionEvent {
        val indices = (0 until pointerCount).filter { getPointerId(it) in keep }
        val properties = Array(indices.size) { i -> MotionEvent.PointerProperties().also { getPointerProperties(indices[i], it) } }
        val changed = indices.indexOfFirst { getPointerId(it) == changedId }
        val alone = indices.size == 1
        val newAction = when (kind) {
            PalmGuard.Kind.Down -> if (alone) MotionEvent.ACTION_DOWN else pointerAction(MotionEvent.ACTION_POINTER_DOWN, changed)
            PalmGuard.Kind.Up -> if (alone) MotionEvent.ACTION_UP else pointerAction(MotionEvent.ACTION_POINTER_UP, changed)
            else -> MotionEvent.ACTION_MOVE
        }
        if (newAction == MotionEvent.ACTION_DOWN) touchStart = eventTime
        // The moves in between are kept, so a swipe is as smooth as without the guard.
        val moves = if (kind == PalmGuard.Kind.Move) historySize else 0
        fun coords(history: Int) = Array(indices.size) { i ->
            MotionEvent.PointerCoords().also {
                if (history < moves) getHistoricalPointerCoords(indices[i], history, it) else getPointerCoords(indices[i], it)
            }
        }
        val first = if (moves > 0) getHistoricalEventTime(0) else eventTime
        val kept = MotionEvent.obtain(
            touchStart, first, newAction, indices.size, properties, coords(0),
            metaState, buttonState, xPrecision, yPrecision, deviceId, edgeFlags, source, flags,
        )
        for (move in 1..moves) {
            kept.addBatch(if (move < moves) getHistoricalEventTime(move) else eventTime, coords(move), metaState)
        }
        return kept
    }

    private fun pointerAction(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
}
