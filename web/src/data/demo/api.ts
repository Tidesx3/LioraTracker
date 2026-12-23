import { daysBetween, plusDays, weekStart } from '../days'
import { Declined, type Source } from '../source'
import type {
  Api,
  Best,
  Day,
  DayValue,
  EntryDraft,
  ExerciseLogged,
  Metric,
  MuscleSets,
  Planned,
  RecordKind,
  RecordSet,
  RepMax,
  SetDone,
  SetDraft,
  Totals,
  Tracking,
  WeekSum,
  WorkoutBrief,
} from '../types'
import {
  byId,
  catalog,
  type DemoSession,
  type DemoWorkout,
  type DemoRoutine,
  GOAL,
  measurements,
  next,
  noteOf,
  photoDays,
  type PlannedUp,
  routines,
  TODAY,
  workouts,
} from './training'

// Answers what the server will, from the made-up training. The rules here are only as good as a demo needs: the real
// ones are Kotlin, in core/domain, and stay there.

const dayOf = (workout: DemoWorkout): Day => workout.start.slice(0, 10)
const hard = (sets: SetDone[]) => sets.filter((set) => set.type !== 'warmup')
const oneRepMax = ({ weight = 0, reps = 0 }: SetDone) =>
  Math.round((reps === 1 ? weight : weight * (1 + reps / 30)) * 10) / 10
const volumeOf = (sets: SetDone[]) => hard(sets).reduce((sum, set) => sum + (set.weight ?? 0) * (set.reps ?? 0), 0)
const mostOf = (sets: SetDone[], value: (set: SetDone) => number) => Math.max(...hard(sets).map(value))

type DemoMetric = Exclude<Metric, 'total_duration' | 'longest_distance' | 'best_pace' | 'least_assistance'>
const MEASURES: Record<DemoMetric, (sets: SetDone[]) => number> = {
  estimated_1rm: (sets) => mostOf(sets, oneRepMax),
  heaviest_weight: (sets) => mostOf(sets, (set) => set.weight ?? 0),
  volume: volumeOf,
  most_reps: (sets) => mostOf(sets, (set) => set.reps ?? 0),
  total_reps: (sets) => hard(sets).reduce((sum, set) => sum + (set.reps ?? 0), 0),
  longest_duration: (sets) => mostOf(sets, (set) => set.seconds ?? 0),
}
const trackingOf = (exercise: string): Tracking => byId.get(exercise)!.tracking
const metricsOf = (exercise: string): DemoMetric[] => {
  const tracking = trackingOf(exercise)
  if (tracking === 'duration') return ['longest_duration']
  if (tracking === 'bodyweight_reps') return ['most_reps', 'total_reps']
  return ['estimated_1rm', 'heaviest_weight', 'volume', 'total_reps']
}
const RECORDS: Partial<Record<Metric, RecordKind>> = {
  estimated_1rm: 'estimated_1rm',
  heaviest_weight: 'heaviest_weight',
  most_reps: 'most_reps',
  longest_duration: 'longest_duration',
}

interface Done {
  workout: DemoWorkout
  session: DemoSession
}
const sessionsOf = new Map<string, Done[]>()
const records: RecordSet[] = []
for (const workout of workouts) {
  for (const session of workout.exercises) {
    const before = sessionsOf.get(session.id) ?? []
    for (const metric of metricsOf(session.id)) {
      const kind = RECORDS[metric]
      if (!kind || before.length === 0) continue
      const value = MEASURES[metric](session.sets)
      const best = Math.max(...before.map((done) => MEASURES[metric](done.session.sets)))
      if (value <= best) continue
      records.push({
        exerciseId: session.id,
        exercise: '',
        tracking: trackingOf(session.id),
        kind,
        value,
        before: best,
        day: dayOf(workout),
        workoutId: workout.id,
      })
    }
    sessionsOf.set(session.id, [...before, { workout, session }])
  }
}
const isRecordIn = (workout: string, exercise: string) =>
  records.some((record) => record.workoutId === workout && record.exerciseId === exercise)

const pointsOf = (exercise: string, metric: DemoMetric): DayValue[] =>
  (sessionsOf.get(exercise) ?? []).map(({ workout, session }) => ({
    day: dayOf(workout),
    value: MEASURES[metric](session.sets),
  }))

/** Since when an exercise's best stands, when that's three weeks or longer. */
function stalledSince(exercise: string): Day | undefined {
  const points = pointsOf(exercise, metricsOf(exercise)[0]!)
  const best = Math.max(...points.map((point) => point.value))
  const day = points.find((point) => point.value === best)!.day
  return daysBetween(day, TODAY) >= 28 ? day : undefined
}
const weeksSince = (day: Day | undefined) => (day ? Math.floor(daysBetween(day, TODAY) / 7) : undefined)

function musclesOf(done: DemoWorkout[]): MuscleSets {
  const sets: MuscleSets = {}
  for (const session of done.flatMap((workout) => workout.exercises)) {
    const { primary, secondary } = byId.get(session.id)!
    const count = hard(session.sets).length
    for (const muscle of primary) sets[muscle] = (sets[muscle] ?? 0) + count
    for (const muscle of secondary) sets[muscle] = (sets[muscle] ?? 0) + count / 2
  }
  return sets
}

const BAR = 20
const PLATES = [25, 20, 15, 10, 5, 2.5, 1.25]
function platesFor(weight = BAR): number[] {
  let left = (weight - BAR) / 2
  return PLATES.flatMap((plate) => {
    const count = Math.floor(left / plate)
    left -= count * plate
    return Array(count).fill(plate) as number[]
  })
}

const sum = (values: number[]) => values.reduce((all, value) => all + value, 0)
const setsIn = (workout: DemoWorkout) => sum(workout.exercises.map((session) => hard(session.sets).length))
const volumeIn = (workout: DemoWorkout) => sum(workout.exercises.map((session) => volumeOf(session.sets)))
const totalsOf = (done: DemoWorkout[]): Totals => ({
  workouts: done.length,
  minutes: sum(done.map((workout) => workout.minutes)),
  volume: sum(done.map(volumeIn)),
  sets: sum(done.map(setsIn)),
})
const during = (from: Day, days: number) =>
  workouts.filter((workout) => dayOf(workout) >= from && dayOf(workout) < plusDays(from, days))

const upNext = routines.find((routine) => routine.id === next)!

const YEAR = 53
const weeks = Array.from({ length: YEAR }, (_, nth): WeekSum => {
  const from = plusDays(weekStart(TODAY), (nth - YEAR + 1) * 7)
  const done = during(from, 7)
  const { workouts: count, volume, sets } = totalsOf(done)
  return { from, workouts: count, volume, sets, muscles: musclesOf(done), result: 'missed' }
})
// Every four weeks that reach the goal earn one that may fall short, two at the most.
let streak = 0
let restWeeks = 0
for (const [nth, week] of weeks.entries()) {
  if (week.workouts >= GOAL) {
    week.result = 'met'
    streak += 1
    if (streak % 4 === 0) restWeeks = Math.min(2, restWeeks + 1)
  } else if (nth === YEAR - 1) {
    week.result = undefined
  } else if (streak > 0 && restWeeks > 0) {
    week.result = 'rested'
    restWeeks -= 1
  } else {
    streak = 0
    restWeeks = 0
  }
}

function training(language: 'en' | 'de'): Api {
  const nameOf = (exercise: string) => byId.get(exercise)!.names[language]
  const pictureOf = (exercise: string) => byId.get(exercise)!.pictures[0]
  const brief = (workout: DemoWorkout): WorkoutBrief => ({
    id: workout.id,
    name: workout.routine,
    start: workout.start,
    minutes: workout.minutes,
    volume: volumeIn(workout),
    sets: sum(workout.exercises.map((session) => session.sets.length)),
    records: workout.exercises.filter((session) => isRecordIn(workout.id, session.id)).length,
  })
  const latest = [...workouts].reverse()
  const lastDone = (routine: DemoRoutine) =>
    latest.find((workout) => workout.routine === routine.name)?.start.slice(0, 10)
  const planned = (exercise: PlannedUp): Planned => ({
    ...exercise,
    name: nameOf(exercise.id),
    picture: pictureOf(exercise.id),
    tracking: trackingOf(exercise.id),
    ...(byId.get(exercise.id)!.equipment === 'barbell' && {
      plates: platesFor(exercise.weight),
      plateUnit: 'kg',
    }),
  })
  const entry = (id: string, sets: SetDraft[]): EntryDraft => ({
    exerciseId: id,
    name: nameOf(id),
    picture: pictureOf(id),
    tracking: trackingOf(id),
    sets,
  })
  const draftOf = ({ type, weight, reps, seconds }: SetDone): SetDraft => ({
    type,
    weight,
    minReps: reps,
    maxReps: reps,
    seconds,
  })

  const best = (exercise: string): Best => {
    const metric = metricsOf(exercise)[0]!
    const points = pointsOf(exercise, metric)
    const value = Math.max(...points.map((point) => point.value))
    const before = points.filter((point) => point.day <= plusDays(TODAY, -91)).map((point) => point.value)
    return {
      exerciseId: exercise,
      exercise: nameOf(exercise),
      picture: pictureOf(exercise),
      tracking: trackingOf(exercise),
      muscle: byId.get(exercise)!.primary[0]!,
      metric,
      value,
      day: points.find((point) => point.value === value)!.day,
      change: before.length > 0 ? Math.round((value - Math.max(...before)) * 10) / 10 : undefined,
      points: points.slice(-26),
      stalledWeeks: weeksSince(stalledSince(exercise)),
    }
  }

  return {
    async overview() {
      const from = weekStart(TODAY)
      const done = during(from, 7)
      const seen = new Set<string>()
      return {
        week: {
          from,
          goal: GOAL,
          days: done.map(dayOf),
          streak,
          restWeeks,
          workouts: done.map(brief),
          totals: totalsOf(done),
          before: totalsOf(during(plusDays(from, -7), 7)),
          muscles: musclesOf(done),
        },
        next: {
          routineId: upNext.id,
          routine: upNext.name,
          lastDone: lastDone(upNext),
          exercises: upNext.exercises.map(planned),
        },
        // One for each exercise, its latest.
        records: [...records]
          .reverse()
          .filter((record) => !seen.has(record.exerciseId) && seen.add(record.exerciseId))
          .slice(0, 5)
          .map((record) => ({ ...record, exercise: nameOf(record.exerciseId) })),
        lately: latest.slice(0, 4).map(brief),
        stalled: [...sessionsOf.keys()]
          .flatMap((exercise) => {
            const weeks = weeksSince(stalledSince(exercise))
            if (weeks === undefined) return []
            const points = pointsOf(exercise, metricsOf(exercise)[0]!).slice(-16)
            return [{ exerciseId: exercise, exercise: nameOf(exercise), picture: pictureOf(exercise), weeks, points }]
          })
          .sort((a, b) => b.weeks - a.weeks)
          .slice(0, 4),
        bodyweight: measurements[0]!.days.filter((entry) => entry.day >= plusDays(TODAY, -91)),
      }
    },

    async history() {
      return latest.map(brief)
    },

    async workout(id) {
      const at = workouts.findIndex((workout) => workout.id === id)
      const workout = workouts[at]
      if (!workout) return undefined
      const last = workouts
        .slice(0, at)
        .reverse()
        .find((other) => other.routine === workout.routine)
      const exercises = workout.exercises.map((session): ExerciseLogged => {
        const before = hard(last?.exercises.find((other) => other.id === session.id)?.sets ?? [])
        const broken = records.find((record) => record.workoutId === id && record.exerciseId === session.id)
        const measure = metricsOf(session.id)[0]!
        const worth = (set: SetDone) => MEASURES[measure]([set])
        const top = MEASURES[measure](session.sets)
        let nth = 0
        let isMarked = false
        return {
          id: session.id,
          name: nameOf(session.id),
          picture: pictureOf(session.id),
          tracking: trackingOf(session.id),
          note: noteOf(session.id)?.[language],
          sets: session.sets.map((done) => {
            if (done.type === 'warmup') return { done, records: [] }
            const last = before[nth++]
            const isBest = broken !== undefined && !isMarked && worth(done) === top
            isMarked ||= isBest
            const more = last && worth(done) - worth(last)
            return {
              done,
              before: last,
              versus: more === undefined ? undefined : more > 0 ? 'ahead' : more < 0 ? 'behind' : 'level',
              records: isBest ? [{ kind: broken.kind }] : [],
            }
          }),
        }
      })
      return {
        brief: brief(workout),
        notes: workout.notes?.[language],
        exercises,
        muscles: musclesOf([workout]),
        volumeBefore: last && volumeIn(last),
      }
    },

    async workoutDraft(id) {
      const workout = workouts.find((one) => one.id === id)
      if (!workout) return undefined
      return {
        id,
        name: workout.routine,
        notes: workout.notes?.[language],
        start: workout.start,
        minutes: workout.minutes,
        exercises: workout.exercises.map((session, nth) => ({
          ...entry(
            session.id,
            session.sets.map((set, at) => ({ id: `${nth}-${at}`, ...draftOf(set) })),
          ),
          id: String(nth),
        })),
      }
    },

    async newWorkout(from) {
      const routine = routines.find((one) => one.id === from)
      return {
        name: routine?.name,
        start: `${TODAY}T08:41`,
        minutes: 60,
        routine: from,
        exercises:
          routine?.exercises.map((exercise) =>
            entry(exercise.id, hard(sessionsOf.get(exercise.id)?.at(-1)?.session.sets ?? []).map(draftOf)),
          ) ?? [],
      }
    },

    async routines() {
      return {
        folders: [{ id: 'split', name: language === 'de' ? 'Vierer-Split' : 'Four-day split', rotation: true, next }],
        routines: routines.map((routine) => ({
          id: routine.id,
          name: routine.name,
          folder: 'split',
          exercises: routine.exercises.map((exercise) => nameOf(exercise.id)),
          sets: sum(routine.exercises.map((exercise) => exercise.sets)),
          lastDone: lastDone(routine),
        })),
      }
    },

    async routine(id) {
      const routine = routines.find((one) => one.id === id)
      if (!routine) return undefined
      const done = workouts.filter((workout) => workout.routine === routine.name)
      return {
        routine: {
          id,
          name: routine.name,
          folder: 'split',
          exercises: routine.exercises.map(({ id, sets, minReps, maxReps, weight }, nth) => ({
            ...entry(
              id,
              Array.from({ length: sets }, (_, at) => ({
                id: `${nth}-${at}`,
                type: 'normal',
                weight,
                ...(trackingOf(id) === 'duration' ? { seconds: minReps } : { minReps, maxReps }),
              })),
            ),
            id: String(nth),
            note: noteOf(id)?.[language],
            progression: weight ? 'double' : undefined,
          })),
        },
        folder: language === 'de' ? 'Vierer-Split' : 'Four-day split',
        planned: routine.exercises.map(planned),
        lastDone: lastDone(routine),
        times: done.length,
        muscles: musclesOf(done.slice(-1)),
      }
    },

    async lastSets(exercise) {
      return { sets: (sessionsOf.get(exercise)?.at(-1)?.session.sets ?? []).map(draftOf) }
    },

    async warmups(_, weight) {
      const step = (share: number) => Math.max(BAR, Math.round((weight * share) / 2.5) * 2.5)
      const ramp = [
        { weight: BAR, reps: 10 },
        { weight: step(0.55), reps: 5 },
        { weight: step(0.8), reps: 3 },
      ]
      return {
        sets: ramp
          .filter((set) => set.weight < weight)
          .map((set): SetDraft => ({ type: 'warmup', weight: set.weight, minReps: set.reps, maxReps: set.reps })),
      }
    },

    async progress() {
      return {
        streak,
        restWeeks,
        weeks,
        days: workouts.map((workout) => ({
          day: dayOf(workout),
          sets: setsIn(workout),
          workouts: [{ id: workout.id, name: workout.routine }],
        })),
        bests: [...sessionsOf.keys()].map(best).sort((a, b) => b.day.localeCompare(a.day)),
      }
    },

    // The server finds more: other names, typos.
    async found(text) {
      const plain = (one: string) => one.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase()
      const words = plain(text).split(/\s+/)
      const names = (exercise: (typeof catalog)[number]) => plain(Object.values(exercise.names).join(' '))
      return {
        ids: catalog.filter((one) => words.every((word) => names(one).includes(word))).map((one) => one.id),
      }
    },

    async exercises() {
      return catalog.map((exercise) => ({
        id: exercise.id,
        name: exercise.names[language],
        picture: exercise.pictures[0],
        primary: exercise.primary,
        tracking: exercise.tracking,
        equipment: exercise.equipment,
        own: false,
        hidden: false,
        sessions: sessionsOf.get(exercise.id)?.length ?? 0,
        lastDone: sessionsOf.get(exercise.id)?.at(-1)?.workout.start.slice(0, 10),
      }))
    },

    async exercise(id) {
      const exercise = byId.get(id)
      if (!exercise) return undefined
      const done = sessionsOf.get(id) ?? []
      const maxes = new Map<number, RepMax>()
      for (const { workout, session } of done) {
        for (const { weight, reps } of hard(session.sets)) {
          if (weight && reps && weight > (maxes.get(reps)?.weight ?? 0)) {
            maxes.set(reps, { reps, weight, day: dayOf(workout) })
          }
        }
      }
      // What's lighter than one with more reps says nothing.
      const isTelling = (max: RepMax) =>
        [...maxes.values()].every((other) => other.reps <= max.reps || other.weight < max.weight)
      const metrics = metricsOf(id)
      return {
        id,
        name: exercise.names[language],
        tracking: exercise.tracking,
        equipment: exercise.equipment,
        primary: exercise.primary,
        secondary: exercise.secondary,
        pictures: exercise.pictures,
        howTo: exercise.howTo,
        note: noteOf(id)?.[language],
        own: false,
        hidden: false,
        usualRest: 120,
        usualWarmupRest: 60,
        routines: routines
          .filter((routine) => routine.exercises.some((one) => one.id === id))
          .map(({ id, name }) => ({ id, name })),
        stalledWeeks: done.length > 0 ? weeksSince(stalledSince(id)) : undefined,
        metrics: metrics.map((metric) => ({ metric, points: pointsOf(id, metric) })),
        records: metrics.flatMap((metric) => {
          const kind = RECORDS[metric]
          if (!kind || done.length === 0) return []
          const points = pointsOf(id, metric)
          const value = Math.max(...points.map((point) => point.value))
          return [{ kind, value, day: points.find((point) => point.value === value)!.day }]
        }),
        repMaxes: [...maxes.values()].filter(isTelling).sort((a, b) => a.reps - b.reps),
        sessions: [...done].reverse().map(({ workout, session }) => ({
          workoutId: workout.id,
          workout: workout.routine,
          day: dayOf(workout),
          sets: session.sets,
          isRecord: isRecordIn(workout.id, id),
        })),
      }
    },

    async body() {
      const weights = measurements[0]!.days
      const photos = photoDays.flatMap((day) =>
        (['front', 'side', 'back'] as const).map((pose) => ({
          id: `${day}-${pose}`,
          day,
          pose,
          weight: weights.findLast((entry) => entry.day <= day)?.value,
        })),
      )
      return { measurements, photos }
    },

    photo: () => undefined,

    async server() {
      return {
        address: 'http://192.168.178.20:5467',
        code: '4F7K-29QX',
        phones: [{ id: 'phone', name: language === 'de' ? 'Handy' : 'Phone', seen: `${TODAY}T09:36`, mayWrite: true }],
        agents: [{ id: 'claude', name: 'Claude', seen: `${TODAY}T08:58`, mayWrite: true }],
        changes: [
          {
            id: 'c2',
            at: `${TODAY}T08:58`,
            by: 'Claude',
            things: [{ what: 'routines', did: 'changed', name: 'Legs', id: 'legs' }],
            undone: false,
            canTurn: true,
          },
          {
            id: 'c1',
            at: `${plusDays(TODAY, -2)}T19:20`,
            things: [{ what: 'measurements', did: 'added', day: plusDays(TODAY, -2), id: 'm' }],
            undone: false,
            canTurn: true,
          },
        ],
        backups: [0, 1, 2].map((ago) => ({
          name: `liora-${plusDays(TODAY, -ago)}.zip`,
          at: `${plusDays(TODAY, -ago)}T03:00`,
          bytes: 3_400_000 - ago * 12_000,
        })),
        backupFailed: false,
        newerPhone: false,
        version: '0.4.12',
      }
    },
  }
}

export const demo: Source = {
  isDemo: true,
  status: async () => ({
    now: `${TODAY}T09:41`,
    units: { weight: 'kg', length: 'cm', distance: 'km' },
    weekStartsOn: 1,
    phone: { name: 'Phone', seen: `${TODAY}T09:36` },
    needsYou: false,
    state: '',
  }),
  training,
  change: () => Promise.reject(new Declined('demo')),
}
