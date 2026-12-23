import { daysBetween, plusDays } from '../days'
import type { Day, DayValue, Equipment, MeasuredDays, Moment, Muscle, SetDone, Tracking } from '../types'
import catalogJson from './catalog.json'

// Most of a year of training nobody ever did: four days a week, double progression, a holiday, a press that's stuck.
// Always the same, so a design can be compared with the one before.

export interface CatalogExercise {
  id: string
  names: { en: string; de: string }
  tracking: Tracking
  equipment: Equipment
  primary: Muscle[]
  secondary: Muscle[]
  pictures: string[]
  howTo: string[]
}

interface Plan {
  name: string
  sets: number
  reps: [number, number]
  start?: number
  step?: number
  /** How likely a set gets one rep more than last time. */
  pace: number
  /** From this day on it no longer moves. */
  stuckFrom?: Day
}

export interface DemoSession {
  id: string
  sets: SetDone[]
}

export interface DemoWorkout {
  id: string
  routine: string
  start: Moment
  minutes: number
  notes?: Said
  exercises: DemoSession[]
}

export const TODAY: Day = '2026-12-23'
export const GOAL = 4
const FIRST: Day = '2026-02-02'

const slug = (name: string) =>
  name
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '')

export const catalog: CatalogExercise[] = (catalogJson as Omit<CatalogExercise, 'id'>[]).map((exercise) => ({
  ...exercise,
  id: slug(exercise.names.en),
}))
export const byId = new Map(catalog.map((exercise) => [exercise.id, exercise]))

const PLANS: Record<string, Plan[]> = {
  Push: [
    { name: 'Barbell Bench Press', sets: 3, reps: [6, 8], start: 60, step: 2.5, pace: 0.5 },
    {
      name: 'Overhead Press (Barbell)',
      sets: 3,
      reps: [6, 8],
      start: 37.5,
      step: 2.5,
      pace: 0.4,
      stuckFrom: '2026-11-10',
    },
    { name: 'Incline Dumbbell Press', sets: 3, reps: [8, 12], start: 20, step: 2, pace: 0.62 },
    { name: 'Side Lateral Raise', sets: 3, reps: [12, 15], start: 8, step: 1, pace: 0.45 },
    { name: 'Triceps Pushdown', sets: 3, reps: [10, 12], start: 20, step: 2.5, pace: 0.5 },
  ],
  Pull: [
    { name: 'Barbell Deadlift', sets: 3, reps: [4, 6], start: 90, step: 5, pace: 0.5 },
    { name: 'Pull-Up', sets: 3, reps: [5, 14], pace: 0.2 },
    { name: 'Bent Over Barbell Row', sets: 3, reps: [8, 10], start: 50, step: 2.5, pace: 0.5 },
    { name: 'Face Pull', sets: 3, reps: [12, 15], start: 15, step: 2.5, pace: 0.4 },
    { name: 'Barbell Curl', sets: 3, reps: [8, 12], start: 22.5, step: 2.5, pace: 0.48 },
  ],
  Legs: [
    { name: 'Barbell Squat', sets: 4, reps: [5, 8], start: 75, step: 2.5, pace: 0.56 },
    { name: 'Romanian Deadlift', sets: 3, reps: [8, 10], start: 70, step: 2.5, pace: 0.44 },
    { name: 'Leg Press', sets: 3, reps: [10, 12], start: 130, step: 10, pace: 0.45 },
    { name: 'Lying Leg Curl', sets: 3, reps: [10, 12], start: 30, step: 2.5, pace: 0.42 },
    { name: 'Standing Calf Raise (Machine)', sets: 4, reps: [10, 15], start: 60, step: 5, pace: 0.55 },
  ],
  Upper: [
    { name: 'Dumbbell Bench Press', sets: 3, reps: [8, 12], start: 24, step: 2, pace: 0.6 },
    { name: 'Wide-Grip Lat Pulldown', sets: 3, reps: [8, 12], start: 45, step: 2.5, pace: 0.42 },
    { name: 'Dumbbell Shoulder Press', sets: 3, reps: [8, 12], start: 16, step: 2, pace: 0.5 },
    { name: 'Seated Cable Row', sets: 3, reps: [8, 12], start: 45, step: 2.5, pace: 0.52 },
    { name: 'Hammer Curl', sets: 3, reps: [10, 12], start: 10, step: 1, pace: 0.42 },
    { name: 'Plank', sets: 3, reps: [45, 120], pace: 0.4 },
  ],
}
const ROTATION = ['Push', 'Pull', 'Legs', 'Upper']
/** Monday, Tuesday, Thursday, Saturday. */
const TRAINING_DAYS = [0, 1, 3, 5]
const HOLIDAY = ['2026-08-10', '2026-08-23'] as const

type Said = { en: string; de: string }
const NOTES: Record<string, Said> = {
  'barbell-bench-press': {
    en: 'Feet planted, pause on the chest. Rack height 6.',
    de: 'Füße fest am Boden, kurz auf der Brust halten. Ablage auf 6.',
  },
  'barbell-squat': {
    en: 'Safety pins at 9. Warm the hips up first.',
    de: 'Sicherung auf 9. Vorher die Hüfte aufwärmen.',
  },
  'lying-leg-curl': { en: 'Pad one notch lower than it looks.', de: 'Polster eine Stufe tiefer, als es aussieht.' },
}
const WORKOUT_NOTES: Said[] = [
  { en: 'Slept badly, still got it done.', de: 'Schlecht geschlafen, trotzdem durchgezogen.' },
  { en: 'Moved well from the first set.', de: 'Lief vom ersten Satz an.' },
  { en: 'Gym was packed, skipped the small talk.', de: 'Studio war voll, Smalltalk gespart.' },
  { en: 'Shoulder felt fine again.', de: 'Schulter war wieder gut.' },
]

/** Random numbers that are the same every time. */
function dice(seed: number) {
  let state = seed
  return () => {
    state = (state + 0x6d2b79f5) | 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4_294_967_296
  }
}

interface State {
  weight?: number
  reps: number[]
  /** The step the last session earned. */
  earned: number
}

export interface PlannedUp {
  id: string
  sets: number
  minReps: number
  maxReps: number
  weight?: number
  step?: number
}

/** A routine as its next start would have it. */
export interface DemoRoutine {
  id: string
  name: string
  exercises: PlannedUp[]
}

function train(): { workouts: DemoWorkout[]; routines: DemoRoutine[]; next: string } {
  const roll = dice(7)
  const states = new Map<string, State>()
  for (const plan of Object.values(PLANS).flat()) {
    states.set(plan.name, { weight: plan.start, reps: Array(plan.sets).fill(plan.reps[0]) as number[], earned: 0 })
  }

  const session = (plan: Plan, day: Day): DemoSession => {
    const state = states.get(plan.name)!
    const [low, top] = plan.reps
    const isTime = plan.name === 'Plank'
    const sets: SetDone[] = state.reps.map((reps) =>
      isTime
        ? { type: 'normal', seconds: reps }
        : { type: 'normal', weight: state.weight, reps: Math.max(low - 1, reps) },
    )
    if (plan.name === 'Barbell Bench Press' || plan.name === 'Barbell Squat' || plan.name === 'Barbell Deadlift') {
      const half = Math.max(20, Math.round((state.weight! * 0.55) / 2.5) * 2.5)
      sets.unshift({ type: 'warmup', weight: half, reps: 6 })
    }
    const isStuck = plan.stuckFrom !== undefined && day >= plan.stuckFrom
    state.earned = 0
    if (plan.step !== undefined && state.reps.every((reps) => reps >= top) && !isStuck) {
      state.weight = state.weight! + plan.step
      state.earned = plan.step
      state.reps = state.reps.map((_, set) => low + (set === 0 && roll() < 0.6 ? 1 : 0))
    } else {
      state.reps = state.reps.map((reps, set) => {
        if (isStuck) return Math.min(top - 1, low + (roll() < 0.5 ? 1 : 0))
        const chance = roll()
        const more = isTime ? 5 : 1
        if (chance < plan.pace - set * 0.04) return Math.min(top, reps + more)
        return chance > 0.96 ? Math.max(low, reps - more) : reps
      })
    }
    return { id: slug(plan.name), sets }
  }

  const workouts: DemoWorkout[] = []
  for (let week = FIRST; week <= TODAY; week = plusDays(week, 7)) {
    for (const [nth, weekday] of TRAINING_DAYS.entries()) {
      const day = plusDays(week, weekday)
      if (day >= TODAY) break
      const away = day >= HOLIDAY[0] && day <= HOLIDAY[1]
      // A day falls out now and then, though not lately: there's a streak to show.
      if (away || (day < '2026-10-12' && roll() < 0.08)) continue
      const routine = ROTATION[workouts.length % ROTATION.length]!
      const hour = nth === 3 ? 10 : 17 + Math.floor(roll() * 2)
      const minute = String(Math.floor(roll() * 12) * 5).padStart(2, '0')
      workouts.push({
        id: `w${workouts.length + 1}`,
        routine,
        start: `${day}T${String(hour).padStart(2, '0')}:${minute}`,
        minutes: 52 + Math.floor(roll() * 24),
        notes: roll() < 0.09 ? WORKOUT_NOTES[Math.floor(roll() * WORKOUT_NOTES.length)] : undefined,
        exercises: PLANS[routine]!.map((plan) => session(plan, day)),
      })
    }
  }

  const routines = ROTATION.map((name) => ({
    id: slug(name),
    name,
    exercises: PLANS[name]!.map((plan) => {
      const state = states.get(plan.name)!
      return {
        id: slug(plan.name),
        sets: plan.sets,
        minReps: plan.reps[0],
        maxReps: plan.reps[1],
        weight: state.weight,
        step: state.earned || undefined,
      }
    }),
  }))
  return { workouts, routines, next: slug(ROTATION[workouts.length % ROTATION.length]!) }
}

export const { workouts, routines, next } = train()
export const noteOf = (exercise: string): Said | undefined => NOTES[exercise]

const round = (value: number) => Math.round(value * 10) / 10

function measure(from: number, to: number, noise: number, every: number, seed: number): DayValue[] {
  const roll = dice(seed)
  const span = daysBetween(FIRST, TODAY)
  const days: DayValue[] = []
  for (let nth = 0; nth <= span; nth += every) {
    if (every === 1 && roll() < 0.3) continue
    const share = nth / span
    // Down until autumn, then a little up again.
    const way = share < 0.72 ? Math.sin((share / 0.72) * (Math.PI / 2)) : 1 - (share - 0.72) * 0.6
    days.push({ day: plusDays(FIRST, nth), value: round(from + (to - from) * way + (roll() - 0.5) * noise) })
  }
  return days
}

/** Around the body, given in centimetres. */
const around = (...of: Parameters<typeof measure>) =>
  measure(...of).map(({ day, value }) => ({ day, value: value / 100 }))

export const measurements: MeasuredDays[] = [
  { what: 'bodyweight', days: measure(85.4, 80.6, 1.3, 1, 3) },
  { what: 'body_fat', days: measure(20.1, 15.2, 0.7, 14, 5) },
  { what: 'waist', days: around(91, 83.5, 0.8, 28, 9) },
  { what: 'chest', days: around(101, 105.5, 0.6, 28, 11) },
  { what: 'biceps_left', days: around(35, 37.6, 0.4, 28, 13) },
  { what: 'biceps_right', days: around(35.5, 38, 0.4, 28, 15) },
  { what: 'thigh_left', days: around(57, 59.6, 0.6, 28, 17) },
  { what: 'thigh_right', days: around(57.5, 60, 0.6, 28, 19) },
]

export const photoDays: Day[] = ['2026-12-06', '2026-10-04', '2026-07-05', '2026-04-05', '2026-02-08']
