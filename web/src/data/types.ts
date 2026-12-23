// What the pages show, as the server answers it (server/src/main/kotlin/app/liora/server/web/Answers.kt; a test there
// compares the two). Weights are kilograms, lengths and distances metres, times seconds and paces seconds a kilometre,
// as Liora stores them: Words writes them in the user's units. Days are "2026-12-23" and moments "2026-12-23T18:05",
// where the server is.

export type Day = string
export type Moment = string

export const MUSCLES = [
  'chest',
  'shoulders',
  'triceps',
  'biceps',
  'forearms',
  'lats',
  'middle_back',
  'lower_back',
  'traps',
  'neck',
  'abdominals',
  'quadriceps',
  'hamstrings',
  'glutes',
  'adductors',
  'abductors',
  'calves',
] as const
export type Muscle = (typeof MUSCLES)[number]
/** Hard sets per muscle: full for a primary one, half for a secondary one. */
export type MuscleSets = Partial<Record<Muscle, number>>

export type Equipment =
  | 'barbell'
  | 'dumbbell'
  | 'kettlebell'
  | 'machine'
  | 'cable'
  | 'ez_bar'
  | 'band'
  | 'bodyweight'
  | 'medicine_ball'
  | 'exercise_ball'
  | 'foam_roll'
  | 'other'

/** How an exercise is measured, which decides what a set of it says. */
export type Tracking =
  | 'weight_reps'
  | 'bodyweight_reps'
  | 'weighted_bodyweight'
  | 'assisted_bodyweight'
  | 'duration'
  | 'duration_weight'
  | 'distance_duration'
  | 'weight_distance'

export type WeightUnit = 'kg' | 'lb'
export type BodyLength = 'cm' | 'in'
export type Distance = 'km' | 'mi'

export interface Units {
  weight: WeightUnit
  length: BodyLength
  /** Of runs and rides; carries are in metres or yards to match. */
  distance: Distance
}

/** What every page needs to know, and whether there's anything new for them. */
export interface Status {
  now: Moment
  units: Units
  /** 1 for Monday to 7 for Sunday, as on the phone. */
  weekStartsOn: number
  /** The phone that talked to the server last; none before one was connected. */
  phone?: PhoneSeen
  /** Something on the server's own page needs the user. */
  needsYou: boolean
  /** Another one than before, once what the pages show may have changed. */
  state: string
}

export interface PhoneSeen {
  name: string
  seen: Moment
}

export type SetType = 'normal' | 'warmup' | 'drop' | 'failure'

export interface SetDone {
  type: SetType
  /** The load, what was added to bodyweight, or the assistance. */
  weight?: number
  reps?: number
  seconds?: number
  meters?: number
  rpe?: number
}

export type RecordKind =
  | 'heaviest_weight'
  | 'least_assistance'
  | 'estimated_1rm'
  | 'best_set_volume'
  | 'rep_max'
  | 'most_reps'
  | 'longest_duration'
  | 'longest_distance'
  | 'best_pace'
export type Metric =
  | 'estimated_1rm'
  | 'heaviest_weight'
  | 'volume'
  | 'most_reps'
  | 'total_reps'
  | 'longest_duration'
  | 'total_duration'
  | 'longest_distance'
  | 'best_pace'
  | 'least_assistance'

/** A record, and for the heaviest weight done for so many reps, how many. */
export interface RecordBroken {
  kind: RecordKind
  reps?: number
}

export interface WorkoutBrief {
  id: string
  /** None when the user gave it none. */
  name?: string
  start: Moment
  minutes: number
  volume: number
  sets: number
  records: number
}

export interface Totals {
  workouts: number
  minutes: number
  volume: number
  sets: number
}

export interface DayValue {
  day: Day
  value: number
}

export interface Overview {
  week: Week
  /** What the rotation has next; none without one. */
  next?: NextUp
  /** For each exercise its latest, newest first. */
  records: RecordSet[]
  /** The latest workouts, newest first; none before the first. */
  lately: WorkoutBrief[]
  /** The longest stuck first. */
  stalled: StalledLift[]
  /** The last three months. */
  bodyweight: DayValue[]
}

export interface Week {
  from: Day
  /** Training days to aim for; none was chosen without it. */
  goal?: number
  /** The days trained. */
  days: Day[]
  /** Weeks in a row that reached the goal. */
  streak: number
  restWeeks: number
  workouts: WorkoutBrief[]
  totals: Totals
  /** The whole week before. */
  before: Totals
  muscles: MuscleSets
}

export interface NextUp {
  routine: string
  lastDone?: Day
  exercises: Planned[]
}

/** An exercise as its next start will have it. */
export interface Planned {
  id: string
  name: string
  tracking: Tracking
  /** Its working sets. */
  sets: number
  minReps?: number
  maxReps?: number
  seconds?: number
  meters?: number
  /** The heaviest of them. */
  weight?: number
  /** How much more than last time, when progression earned it. */
  step?: number
  /** What goes on each side of the bar, heaviest first; none for what takes no plates. */
  plates?: number[]
  /** What the plates are counted in at the gym in use. */
  plateUnit?: WeightUnit
}

export interface RecordSet {
  exerciseId: string
  exercise: string
  tracking: Tracking
  kind: RecordKind
  reps?: number
  value: number
  /** What it was before. */
  before?: number
  day: Day
  workoutId: string
}

export interface StalledLift {
  exerciseId: string
  exercise: string
  weeks: number
  points: DayValue[]
}

export interface Workout {
  brief: WorkoutBrief
  notes?: string
  exercises: ExerciseLogged[]
  muscles: MuscleSets
  /** The volume of the workout before it from the same routine. */
  volumeBefore?: number
}

export interface ExerciseLogged {
  id: string
  name: string
  tracking: Tracking
  /** "A" for the exercises of the first superset, and so on. */
  superset?: string
  /** What was written about it that day. */
  note?: string
  sets: SetLogged[]
}

export type Versus = 'ahead' | 'level' | 'behind'

export interface SetLogged {
  done: SetDone
  /** The same set last time. */
  before?: SetDone
  versus?: Versus
  records: RecordBroken[]
}

export interface Progress {
  streak: number
  restWeeks: number
  /** The weeks of the last year, oldest first, this one last. */
  weeks: WeekSum[]
  /** The days trained in them, oldest first. */
  days: TrainedDay[]
  /** Every trained exercise's best, the newest first. */
  bests: Best[]
}

export type WeekResult = 'met' | 'rested' | 'missed'

export interface WeekSum {
  from: Day
  workouts: number
  volume: number
  sets: number
  muscles: MuscleSets
  /** How it went against the goal; none before the first week trained, or while it's still open. */
  result?: WeekResult
}

export interface TrainedDay {
  day: Day
  sets: number
  workouts: WorkoutNamed[]
}

export interface WorkoutNamed {
  id: string
  name?: string
}

export interface Best {
  exerciseId: string
  exercise: string
  tracking: Tracking
  muscle?: Muscle
  metric: Metric
  value: number
  day: Day
  /** How far it moved in the last three months; none for what's newer than that. */
  change?: number
  points: DayValue[]
  /** Whole weeks since the best, while stalled. */
  stalledWeeks?: number
}

export interface ExerciseInList {
  id: string
  name: string
  /** Its other names, which find it too. */
  also: string[]
  primary: Muscle[]
  sessions: number
  lastDone?: Day
}

export interface ExercisePage {
  id: string
  name: string
  tracking: Tracking
  equipment: Equipment
  primary: Muscle[]
  secondary: Muscle[]
  /** The exercise's own note. */
  note?: string
  stalledWeeks?: number
  /** What can be charted, the one that tells its progress first. */
  metrics: Curve[]
  records: RecordHeld[]
  repMaxes: RepMax[]
  /** Newest first. */
  sessions: Session[]
}

export interface Curve {
  metric: Metric
  /** A session each, oldest first. */
  points: DayValue[]
}

export interface RecordHeld {
  kind: RecordKind
  value: number
  day: Day
}

/** The heaviest weight done for so many reps. */
export interface RepMax {
  reps: number
  weight: number
  day: Day
}

export interface Session {
  workoutId: string
  workout?: string
  day: Day
  sets: SetDone[]
  isRecord: boolean
}

export type Measurement =
  | 'bodyweight'
  | 'body_fat'
  | 'neck'
  | 'shoulders'
  | 'chest'
  | 'biceps_left'
  | 'biceps_right'
  | 'forearm_left'
  | 'forearm_right'
  | 'abdomen'
  | 'waist'
  | 'hips'
  | 'thigh_left'
  | 'thigh_right'
  | 'calf_left'
  | 'calf_right'

export interface Body {
  /** Everything that was ever measured, bodyweight first. */
  measurements: MeasuredDays[]
  /** Newest first. */
  photos: Photo[]
}

export interface MeasuredDays {
  what: Measurement
  /** Oldest first. */
  days: DayValue[]
}

export type Pose = 'front' | 'side' | 'back'

export interface Photo {
  id: string
  day: Day
  pose?: Pose
  /** What the user weighed around then. */
  weight?: number
}

/** Everything the pages ask for; what's undefined isn't there (any more). */
export interface Api {
  overview(): Promise<Overview>
  history(): Promise<WorkoutBrief[]>
  workout(id: string): Promise<Workout | undefined>
  progress(): Promise<Progress>
  exercises(): Promise<ExerciseInList[]>
  exercise(id: string): Promise<ExercisePage | undefined>
  body(): Promise<Body>
  /** Where a photo's image is; the made-up training has none. */
  photo(id: string): string | undefined
}
