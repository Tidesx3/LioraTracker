import type { EntryDraft, ExerciseInList, SetDraft, Tracking } from './types'

// How a routine's or a workout's exercises and sets change while they're edited, by the rules the phone's editor has
// (core/domain, RoutineSetEdits and Supersets). It only prepares what's sent: the server decides what it means.

/** A set in the editor. */
export interface SetEdit extends SetDraft {
  /** Tells it from the others, whether or not it has an id. */
  key: string
  /** What only came down from the set above, rather than being typed or saved. */
  carried: SetField[]
}

/** An exercise in the editor. */
export interface EntryEdit extends Omit<EntryDraft, 'sets'> {
  key: string
  sets: SetEdit[]
}

export type SetField = 'weight' | 'reps' | 'seconds' | 'meters' | 'rpe'
const CARRIED = ['weight', 'reps', 'seconds', 'meters'] as const

let made = 0
const newKey = () => `new-${(made += 1)}`

/** What a set of an exercise that's measured like this says. */
export const COLUMNS: Record<Tracking, SetField[]> = {
  weight_reps: ['weight', 'reps'],
  bodyweight_reps: ['reps'],
  weighted_bodyweight: ['weight', 'reps'],
  assisted_bodyweight: ['weight', 'reps'],
  duration: ['seconds'],
  duration_weight: ['weight', 'seconds'],
  distance_duration: ['meters', 'seconds'],
  weight_distance: ['weight', 'meters'],
}

/** Whether everything a set says that's measured like [other] has a place in one measured like [tracking]. */
export const takesSetsOf = (tracking: Tracking, other: Tracking): boolean =>
  COLUMNS[other].every((field) => COLUMNS[tracking].includes(field))

export const toEdit = (entries: EntryDraft[]): EntryEdit[] => entries.map(entryToEdit)
const entryToEdit = (entry: EntryDraft): EntryEdit => ({
  ...entry,
  key: entry.id ?? newKey(),
  sets: entry.sets.map(setToEdit),
})
export const setToEdit = (set: SetDraft): SetEdit => ({ ...set, key: set.id ?? newKey(), carried: [] })

export const toDraft = (entries: EntryEdit[]): EntryDraft[] =>
  entries.map(({ key: _, sets, ...entry }) => ({
    ...entry,
    sets: sets.map(({ key: _, carried: __, ...set }) => set),
  }))

const same = (set: SetEdit, other: SetEdit, field: SetField) =>
  field === 'reps' ? set.minReps === other.minReps && set.maxReps === other.maxReps : set[field] === other[field]
const isEmpty = (set: SetEdit, field: SetField) =>
  field === 'reps' ? set.minReps === undefined : set[field] === undefined
const taking = (set: SetEdit, from: SetEdit, field: SetField): SetEdit =>
  field === 'reps' ? { ...set, minReps: from.minReps, maxReps: from.maxReps } : { ...set, [field]: from[field] }

/**
 * The sets with the one at [index] changed. What was typed also fills the sets below it of the same type that are empty
 * or only hold what came down from it, so three sets of 60 kg are typed once. With [onlyNew] it stops at sets that are
 * saved: an empty weight in a workout is what was done, not something left to fill in.
 */
export function changeSet(sets: SetEdit[], index: number, change: Partial<SetDraft>, onlyNew = false): SetEdit[] {
  const before = sets[index]
  if (!before) return sets
  const after: SetEdit = { ...before, ...change }
  const result = [...sets]
  result[index] = after
  for (const field of CARRIED) {
    if (same(before, after, field)) continue
    // Typed here now: what's above no longer reaches it.
    result[index] = { ...result[index]!, carried: result[index]!.carried.filter((one) => one !== field) }
    for (let below = index + 1; below < result.length; below += 1) {
      const set = result[below]!
      const isCarried = set.carried.includes(field) && same(set, before, field)
      const isOpen = isCarried || (isEmpty(set, field) && !(onlyNew && set.id !== undefined))
      if (set.type !== before.type || !isOpen) break
      result[below] = {
        ...taking(set, after, field),
        carried: isCarried ? set.carried : [...set.carried, field],
      }
    }
  }
  return result
}

/** Another set like the last one, which is what it mostly is. */
export function addSet(sets: SetEdit[]): SetEdit[] {
  const last = sets.at(-1)
  if (!last) return [setToEdit({ type: 'normal' })]
  const { type, weight, minReps, maxReps, seconds, meters } = last
  const added = setToEdit({ type, weight, minReps, maxReps, seconds, meters })
  return [...sets, { ...added, carried: CARRIED.filter((field) => !isEmpty(added, field)) }]
}

/** The warm-ups before the working sets, in place of those that were there. */
export const withWarmups = (sets: SetEdit[], warmups: SetDraft[]): SetEdit[] => [
  ...warmups.map(setToEdit),
  ...sets.filter((set) => set.type !== 'warmup'),
]

export const without = <Item>(items: Item[], index: number): Item[] => items.filter((_, nth) => nth !== index)
export const replaced = <Item>(items: Item[], index: number, item: Item): Item[] =>
  items.map((one, nth) => (nth === index ? item : one))
export function moved<Item>(items: Item[], from: number, to: number): Item[] {
  const result = [...items]
  result.splice(to, 0, ...result.splice(from, 1))
  return result
}

const letterOf = (nth: number): string => {
  const letter = String.fromCharCode(65 + (nth % 26))
  return nth < 26 ? letter : letterOf(Math.floor(nth / 26) - 1) + letter
}

/**
 * Supersets in order again after something moved: one that fell apart becomes one for each run that's left, an exercise
 * that's alone leaves its superset, and they're called A, B, C from the top.
 */
export function settled(entries: EntryEdit[]): EntryEdit[] {
  const result = entries.map((entry) => ({ ...entry, superset: undefined as string | undefined }))
  let next = 0
  for (let start = 0; start < entries.length;) {
    const superset = entries[start]!.superset
    let end = start + 1
    while (superset !== undefined && entries[end]?.superset === superset) end += 1
    if (end - start > 1) {
      for (let nth = start; nth < end; nth += 1) result[nth]!.superset = letterOf(next)
      next += 1
    }
    start = end
  }
  return result
}

/** Joins the exercise at [index] and the next, with whatever superset either is in. */
export function linkedWithNext(entries: EntryEdit[], index: number): EntryEdit[] {
  const [one, next] = [entries[index]?.superset, entries[index + 1]?.superset]
  const superset = one ?? next ?? 'new'
  const isNext = (nth: number) => next !== undefined && entries[nth]?.superset === next
  let last = index + 1
  while (isNext(last + 1)) last += 1
  return settled(entries.map((entry, nth) => (nth >= index && nth <= last ? { ...entry, superset } : entry)))
}

/** Takes the exercise at [index] out of its superset; those it kept together fall apart too. */
export const unlinked = (entries: EntryEdit[], index: number): EntryEdit[] =>
  settled(entries.map((entry, nth) => (nth === index ? { ...entry, superset: undefined } : entry)))

const FIRST_SETS = 3

type Picked = Pick<ExerciseInList, 'id' | 'name' | 'picture' | 'tracking'>

/** An exercise that was picked, with [sets] to start from, or a few empty ones. */
export function added({ id, name, picture, tracking }: Picked, sets: SetDraft[] = []): EntryEdit {
  const isCounted = COLUMNS[tracking].includes('reps')
  const start: SetDraft[] =
    sets.length > 0 ? sets : Array.from({ length: isCounted ? FIRST_SETS : 1 }, () => ({ type: 'normal' }))
  return entryToEdit({ exerciseId: id, name, picture, tracking, sets: start })
}

/** Another exercise in its place. Its sets stay, as far as they're measured the same way; a routine's note doesn't. */
export function swapped(entry: EntryEdit, { id, name, picture, tracking }: Picked, isPlan: boolean): EntryEdit {
  const canProgress = tracking === 'weight_reps' || tracking === 'weighted_bodyweight'
  return {
    ...entry,
    exerciseId: id,
    name,
    picture,
    tracking,
    note: isPlan ? undefined : entry.note,
    progression: canProgress ? entry.progression : undefined,
    sets: takesSetsOf(tracking, entry.tracking) ? entry.sets : entry.sets.map(({ type }) => setToEdit({ type })),
  }
}
