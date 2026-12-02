package com.lumenpdf.reader.anki

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Spaced Repetition Scheduler (SM-2 / modern interval steps) mirroring Desktop 1:1.
 */
object AnkiScheduler {

  const val MINUTE_MS: Long = 60_000L
  const val DAY_MS: Long = 86_400_000L

  data class ScheduleOutcome(
    val state: AnkiCardState,
    val dueAt: Long,
    val intervalDays: Double,
    val easeFactor: Double,
    val reps: Int,
    val lapses: Int,
    val delayMs: Long,
  )

  fun formatIntervalLabel(msFromNow: Long): String {
    val mins = max(1, (msFromNow.toDouble() / MINUTE_MS).roundToInt())
    if (mins < 60) return "$mins min"
    val hours = mins / 60.0
    if (hours < 24.0) return "${hours.roundToInt()} h"
    val days = msFromNow.toDouble() / DAY_MS
    if (days < 1.5) return "1 día"
    if (days < 30.0) return "${days.roundToInt()} días"
    val months = days / 30.0
    if (months < 12.0) {
      val label = if (months >= 10.0) "${months.roundToInt()}" else String.format("%.1f", months).replace('.', ',')
      return "$label mes${if (months >= 1.5) "es" else ""}"
    }
    val years = days / 365.0
    val label = String.format("%.1f", years).replace('.', ',')
    return "$label año${if (years >= 1.5) "s" else ""}"
  }

  fun computeNext(
    snapshot: AnkiCardSnapshot,
    rating: Int,
    nowMs: Long = System.currentTimeMillis(),
  ): ScheduleOutcome {
    val baseEase = max(1.3, if (snapshot.easeFactor > 0.0) snapshot.easeFactor else 2.5)
    val baseIvl = max(0.0, snapshot.intervalDays)
    val baseReps = max(0, snapshot.reps)
    val baseLapses = max(0, snapshot.lapses)

    if (snapshot.state == AnkiCardState.NEW ||
      snapshot.state == AnkiCardState.LEARNING ||
      snapshot.state == AnkiCardState.RELEARNING
    ) {
      return when (rating) {
        1 -> {
          val delay = 1 * MINUTE_MS
          ScheduleOutcome(
            state = if (snapshot.state == AnkiCardState.RELEARNING) AnkiCardState.RELEARNING else AnkiCardState.LEARNING,
            dueAt = nowMs + delay,
            intervalDays = if (snapshot.state == AnkiCardState.RELEARNING) max(1.0, baseIvl) else 0.0,
            easeFactor = max(1.3, baseEase - 0.15),
            reps = baseReps + 1,
            lapses = if (snapshot.state == AnkiCardState.RELEARNING) baseLapses + 1 else baseLapses,
            delayMs = delay,
          )
        }
        2 -> {
          val delay = (if (snapshot.state == AnkiCardState.NEW) 6L else 10L) * MINUTE_MS
          ScheduleOutcome(
            state = if (snapshot.state == AnkiCardState.RELEARNING) AnkiCardState.RELEARNING else AnkiCardState.LEARNING,
            dueAt = nowMs + delay,
            intervalDays = baseIvl,
            easeFactor = max(1.3, baseEase - 0.05),
            reps = baseReps + 1,
            lapses = baseLapses,
            delayMs = delay,
          )
        }
        3 -> {
          if (snapshot.state == AnkiCardState.NEW) {
            val delay = 10 * MINUTE_MS
            ScheduleOutcome(
              state = AnkiCardState.LEARNING,
              dueAt = nowMs + delay,
              intervalDays = 0.0,
              easeFactor = baseEase,
              reps = baseReps + 1,
              lapses = baseLapses,
              delayMs = delay,
            )
          } else {
            val nextDays = if (snapshot.state == AnkiCardState.RELEARNING) max(1.0, baseIvl.roundToInt().toDouble()) else 1.0
            val delay = (nextDays * DAY_MS).toLong()
            ScheduleOutcome(
              state = AnkiCardState.REVIEW,
              dueAt = nowMs + delay,
              intervalDays = nextDays,
              easeFactor = baseEase,
              reps = baseReps + 1,
              lapses = baseLapses,
              delayMs = delay,
            )
          }
        }
        else -> {
          val easyDays = if (snapshot.state == AnkiCardState.RELEARNING) max(2.0, (max(1.0, baseIvl) * 1.5).roundToInt().toDouble()) else 4.0
          val delay = (easyDays * DAY_MS).toLong()
          ScheduleOutcome(
            state = AnkiCardState.REVIEW,
            dueAt = nowMs + delay,
            intervalDays = easyDays,
            easeFactor = min(3.5, baseEase + 0.15),
            reps = baseReps + 1,
            lapses = baseLapses,
            delayMs = delay,
          )
        }
      }
    }

    // REVIEW state
    val ivl = max(1.0, baseIvl)
    return when (rating) {
      1 -> {
        val delay = 10 * MINUTE_MS
        ScheduleOutcome(
          state = AnkiCardState.RELEARNING,
          dueAt = nowMs + delay,
          intervalDays = max(1.0, (ivl * 0.25).roundToInt().toDouble()),
          easeFactor = max(1.3, baseEase - 0.20),
          reps = baseReps + 1,
          lapses = baseLapses + 1,
          delayMs = delay,
        )
      }
      2 -> {
        val nextDays = max(ivl + 1.0, (ivl * 1.2).roundToInt().toDouble())
        val delay = (nextDays * DAY_MS).toLong()
        ScheduleOutcome(
          state = AnkiCardState.REVIEW,
          dueAt = nowMs + delay,
          intervalDays = nextDays,
          easeFactor = max(1.3, baseEase - 0.15),
          reps = baseReps + 1,
          lapses = baseLapses,
          delayMs = delay,
        )
      }
      3 -> {
        val nextDays = max(ivl + 1.0, (ivl * baseEase).roundToInt().toDouble())
        val delay = (nextDays * DAY_MS).toLong()
        ScheduleOutcome(
          state = AnkiCardState.REVIEW,
          dueAt = nowMs + delay,
          intervalDays = nextDays,
          easeFactor = baseEase,
          reps = baseReps + 1,
          lapses = baseLapses,
          delayMs = delay,
        )
      }
      else -> {
        val nextEase = min(3.5, baseEase + 0.15)
        val nextDays = max(ivl + 2.0, (ivl * nextEase * 1.3).roundToInt().toDouble())
        val delay = (nextDays * DAY_MS).toLong()
        ScheduleOutcome(
          state = AnkiCardState.REVIEW,
          dueAt = nowMs + delay,
          intervalDays = nextDays,
          easeFactor = nextEase,
          reps = baseReps + 1,
          lapses = baseLapses,
          delayMs = delay,
        )
      }
    }
  }

  fun previewIntervals(card: AnkiCard, nowMs: Long = System.currentTimeMillis()): AnkiIntervalPreview {
    val snap = AnkiCardSnapshot(
      state = card.state,
      dueAt = card.dueAt,
      intervalDays = card.intervalDays,
      easeFactor = card.easeFactor,
      reps = card.reps,
      lapses = card.lapses,
    )
    return AnkiIntervalPreview(
      again = formatIntervalLabel(computeNext(snap, 1, nowMs).delayMs),
      hard = formatIntervalLabel(computeNext(snap, 2, nowMs).delayMs),
      good = formatIntervalLabel(computeNext(snap, 3, nowMs).delayMs),
      easy = formatIntervalLabel(computeNext(snap, 4, nowMs).delayMs),
    )
  }
}
