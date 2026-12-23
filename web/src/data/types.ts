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
  routineId: string
  routine: string
  lastDone?: Day
  exercises: Planned[]
}

/** An exercise as its next start will have it. */
export interface Planned {
  id: string
  name: string
  /** Where its photo is, a small one; none without. */
  picture?: string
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
  picture?: string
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
  picture?: string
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
  picture?: string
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
  picture?: string
  primary: Muscle[]
  tracking: Tracking
  equipment: Equipment
  /** One the user made, not one of the built-in ones. */
  own: boolean
  /** Out of the way: it isn't in the list, nor to pick. */
  hidden: boolean
  sessions: number
  lastDone?: Day
}

/** What a search found, the best match first. */
export interface Found {
  ids: string[]
}

export interface ExercisePage {
  id: string
  name: string
  tracking: Tracking
  equipment: Equipment
  primary: Muscle[]
  secondary: Muscle[]
  /** Where its photos are: how it starts, and how it ends. */
  pictures: string[]
  /** How it's done, step by step, in the catalog's English. */
  howTo: string[]
  /** The exercise's own note, for workouts without a routine. */
  note?: string
  own: boolean
  hidden: boolean
  /** Its own rests in seconds, 0 for none; the usual ones without. */
  rest?: number
  warmupRest?: number
  usualRest: number
  usualWarmupRest: number
  /** What a step of its stack adds, when that isn't the gym's. */
  loadStep?: number
  /** The routines it's in. */
  routines: RoutineNamed[]
  stalledWeeks?: number
  /** What can be charted, the one that tells its progress first. */
  metrics: Curve[]
  records: RecordHeld[]
  repMaxes: RepMax[]
  /** Newest first. */
  sessions: Session[]
}

export interface RoutineNamed {
  id: string
  name: string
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

export interface Routines {
  folders: FolderInList[]
  routines: RoutineInList[]
}

export interface FolderInList {
  id: string
  name: string
  /** Its routines take turns, and then whose turn it is: a routine's id. */
  rotation: boolean
  next?: string
}

export interface RoutineInList {
  id: string
  name: string
  /** The id of its folder. */
  folder?: string
  exercises: string[]
  /** Its working sets. */
  sets: number
  lastDone?: Day
}

export interface RoutinePage {
  routine: RoutineDraft
  /** What its folder is called. */
  folder?: string
  /** Its exercises as the next start will have them, in the routine's order. */
  planned: Planned[]
  lastDone?: Day
  /** How often it was done. */
  times: number
  muscles: MuscleSets
}

/** A routine as it's edited: it's sent back whole. */
export interface RoutineDraft {
  /** None for a new one. */
  id?: string
  /** Another one once the routine was changed. */
  version?: string
  name: string
  notes?: string
  /** The id of its folder. */
  folder?: string
  exercises: EntryDraft[]
}

export interface WorkoutDraft {
  /** None for a new one. */
  id?: string
  /** Another one once the workout was changed. */
  version?: string
  name?: string
  notes?: string
  start: Moment
  minutes: number
  /** The id of the routine it followed. */
  routine?: string
  exercises: EntryDraft[]
}

export type Progression = 'double'

/** An exercise in a routine or a workout. */
export interface EntryDraft {
  /** None for a new one. */
  id?: string
  exerciseId: string
  name: string
  picture?: string
  tracking: Tracking
  /** Those next to each other with the same letter are a superset. */
  superset?: string
  /** Seconds; the exercise's own rest, or the usual, without it. */
  rest?: number
  /** A routine's: there every time it's done in it. A workout's: what was written about it that day. */
  note?: string
  /** A routine's: how it moves on. */
  progression?: Progression
  sets: SetDraft[]
}

export interface SetDraft {
  /** None for a new one. */
  id?: string
  type: SetType
  weight?: number
  minReps?: number
  /** The same as the least, unless a routine gives a range. */
  maxReps?: number
  seconds?: number
  meters?: number
  rpe?: number
}

/** Sets to start from: last time's, or a ramp of warm-ups. */
export interface LastSets {
  sets: SetDraft[]
}

/** The page about the server itself. */
export interface ServerPage {
  /** Where phones and agents find the server. */
  address: string
  /** Lets a phone in, once. */
  code: string
  /** The two of them to scan; none on the server's own machine, whose address there is no use elsewhere. */
  qr?: QrDrawing
  phones: Connected[]
  agents: Connected[]
  /** What was changed here lately, by agents and on these pages, newest first. */
  changes: ChangeMade[]
  /** Newest first. */
  backups: BackupKept[]
  /** The last one couldn't be made. */
  backupFailed: boolean
  /** A phone runs a newer Liora than the server, which can't read what it sends then. */
  newerPhone: boolean
  version: string
}

export interface QrDrawing {
  /** How many squares a side has. */
  size: number
  /** The dark ones, as an SVG path. */
  path: string
}

/** A phone or an agent. */
export interface Connected {
  id: string
  name: string
  /** When it was last here; none before its first time. */
  seen?: Moment
  mayWrite: boolean
}

export interface ChangeMade {
  id: string
  at: Moment
  /** The agent's name; none for the user, on these pages. */
  by?: string
  things: ThingChanged[]
  undone: boolean
  /** Whether it can still be undone, or made again. */
  canTurn: boolean
}

export type Part = 'workouts' | 'routines' | 'folders' | 'exercises' | 'measurements' | 'photos' | 'gyms' | 'settings'
export type Did = 'added' | 'changed' | 'deleted'

export interface ThingChanged {
  what: Part
  did: Did
  /** What it's called, as far as it has a name. */
  name?: string
  /** The day a workout, a measurement or a photo is from. */
  day?: Day
  id: string
}

export interface BackupKept {
  /** What to download it by. */
  name: string
  at: Moment
  bytes: number
}

/** An agent let in just now, and its token, which nobody can read again. */
export interface AgentLetIn {
  id: string
  token: string
}

export type Refusal =
  | 'gone'
  | 'changed_since'
  | 'already'
  | 'too_long_ago'
  | 'name_taken'
  | 'in_use'
  | 'sets_logged'
  | 'not_yet'
  | 'not_a_photo'
  | 'no_copy'
  | 'other'

/** Something that couldn't be done, and in English why, for what the page has no words for. */
export interface Refused {
  why: Refusal
  message: string
}

/** What a change answers: what to undo it by, unless nothing changed, and the ids of what it made. */
export interface Changed {
  changeId?: string
  id?: string
  routineId?: string
  folderId?: string
  photo?: string
  token?: string
}

/** Everything the pages ask for; what's undefined isn't there (any more). */
export interface Api {
  overview(): Promise<Overview>
  history(): Promise<WorkoutBrief[]>
  workout(id: string): Promise<Workout | undefined>
  /** The workout to correct it. */
  workoutDraft(id: string): Promise<WorkoutDraft | undefined>
  /** One to fill in: empty, or as starting the routine fills it in. */
  newWorkout(routine?: string): Promise<WorkoutDraft | undefined>
  routines(): Promise<Routines>
  routine(id: string): Promise<RoutinePage | undefined>
  progress(): Promise<Progress>
  /** The most common ones first. */
  exercises(): Promise<ExerciseInList[]>
  found(text: string): Promise<Found>
  exercise(id: string): Promise<ExercisePage | undefined>
  /** The exercise's sets last time, in the routine if it was there. */
  lastSets(exercise: string, routine?: string): Promise<LastSets | undefined>
  /** A ramp of warm-ups up to a weight, as the gym in use can load it. */
  warmups(exercise: string, weight: number): Promise<LastSets | undefined>
  body(): Promise<Body>
  /** Where a photo's image is; the made-up training has none. */
  photo(id: string): string | undefined
  server(): Promise<ServerPage>
}
