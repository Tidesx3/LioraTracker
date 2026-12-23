import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
  added,
  addSet,
  changeSet,
  type EntryEdit,
  linkedWithNext,
  moved,
  settled,
  setToEdit,
  swapped,
  takesSetsOf,
  toDraft,
  toEdit,
  unlinked,
  withWarmups,
} from '../src/data/editing.ts'
import type { SetDraft } from '../src/data/types.ts'

const empty = (count: number) => Array.from({ length: count }, () => setToEdit({ type: 'normal' }))
const saved = (...sets: SetDraft[]) => sets.map((set, nth) => setToEdit({ id: `s${nth}`, ...set }))
const entries = (...supersets: (string | undefined)[]): EntryEdit[] =>
  toEdit(
    supersets.map((superset, nth) => ({
      id: `e${nth}`,
      exerciseId: `x${nth}`,
      name: `X${nth}`,
      tracking: 'weight_reps',
      superset,
      sets: [],
    })),
  )
const supersets = (list: EntryEdit[]) => list.map((entry) => entry.superset ?? '-').join('')

test('What is typed first fills the empty sets below it', () => {
  const sets = changeSet(empty(3), 0, { weight: 60 })
  assert.deepEqual(
    sets.map((set) => set.weight),
    [60, 60, 60],
  )
  // Typed further, it still reaches them, until one of them says something of its own.
  const own = changeSet(changeSet(sets, 0, { weight: 62.5 }), 1, { weight: 55 })
  assert.deepEqual(
    own.map((set) => set.weight),
    [62.5, 55, 55],
  )
  assert.deepEqual(
    changeSet(own, 0, { weight: 70 }).map((set) => set.weight),
    [70, 55, 55],
  )
})

test('Reps come down as the range they are', () => {
  const sets = changeSet(empty(2), 0, { minReps: 8, maxReps: 12 })
  assert.deepEqual([sets[1]!.minReps, sets[1]!.maxReps], [8, 12])
})

test('A set that says something, or is of another type, keeps it and everything below', () => {
  const sets = [setToEdit({ type: 'normal' }), setToEdit({ type: 'drop' }), setToEdit({ type: 'normal' })]
  assert.deepEqual(
    changeSet(sets, 0, { weight: 40 }).map((set) => set.weight),
    [40, undefined, undefined],
  )
  assert.deepEqual(
    changeSet(saved({ type: 'normal' }, { type: 'normal', weight: 50 }), 0, { weight: 40 }).map((set) => set.weight),
    [40, 50],
  )
})

test('In a workout that was done, an empty weight is what was done', () => {
  const sets = [...saved({ type: 'normal' }, { type: 'normal' }), ...empty(1)]
  assert.deepEqual(
    changeSet(sets, 0, { weight: 40 }, true).map((set) => set.weight),
    [40, undefined, undefined],
  )
})

test('Another set is like the last one, without its effort or its id', () => {
  const sets = addSet(saved({ type: 'normal', weight: 80, minReps: 5, maxReps: 5, rpe: 9 }))
  assert.equal(sets.length, 2)
  const { key: _, carried, ...set } = sets[1]!
  assert.deepEqual(JSON.parse(JSON.stringify(set)), { type: 'normal', weight: 80, minReps: 5, maxReps: 5 })
  assert.deepEqual(carried, ['weight', 'reps'])
  assert.equal(addSet([]).length, 1)
})

test('New warm-ups replace the old ones', () => {
  const sets = withWarmups(saved({ type: 'warmup', weight: 20 }, { type: 'normal', weight: 60 }), [
    { type: 'warmup', weight: 30 },
    { type: 'warmup', weight: 45 },
  ])
  assert.deepEqual(
    sets.map((set) => set.weight),
    [30, 45, 60],
  )
})

test('Supersets are linked, joined and fall apart like on the phone', () => {
  assert.equal(supersets(linkedWithNext(entries(undefined, undefined, undefined), 0)), 'AA-')
  assert.equal(supersets(linkedWithNext(entries('A', 'A', undefined), 1)), 'AAA')
  assert.equal(supersets(linkedWithNext(entries('A', 'A', 'B', 'B'), 1)), 'AAAA')
  assert.equal(supersets(linkedWithNext(entries(undefined, 'A', 'A'), 0)), 'AAA')
  assert.equal(supersets(unlinked(entries('A', 'A', 'A'), 1)), '---')
  assert.equal(supersets(unlinked(entries('A', 'A', undefined, 'B', 'B'), 0)), '---AA')
  // One in the middle of two others takes them apart.
  assert.equal(supersets(settled(moved(entries('A', 'A', undefined), 2, 1))), '---')
  assert.equal(supersets(settled(moved(entries('B', 'B', 'A', 'A'), 0, 1))), 'AABB')
})

test('A new exercise starts with last time’s sets, or a few empty ones', () => {
  const bench = { id: 'bench', name: 'Bench', tracking: 'weight_reps' } as const
  assert.equal(added(bench).sets.length, 3)
  assert.equal(added({ id: 'plank', name: 'Plank', tracking: 'duration' }).sets.length, 1)
  assert.equal(added(bench, [{ type: 'normal', weight: 80 }]).sets[0]!.weight, 80)
  assert.equal(added({ ...bench, picture: 'bench.jpg' }).picture, 'bench.jpg')
})

test('Another exercise takes the sets as far as it measures the same', () => {
  const [bench] = toEdit([
    {
      id: 'e',
      exerciseId: 'bench',
      name: 'Bench',
      picture: 'bench.jpg',
      tracking: 'weight_reps',
      progression: 'double',
      note: 'Seat 4',
      sets: [{ id: 's', type: 'normal', weight: 80, minReps: 8, maxReps: 12 }],
    },
  ])
  const dumbbells = swapped(bench!, { id: 'db', name: 'Dumbbells', tracking: 'weight_reps' }, true)
  assert.equal(dumbbells.sets[0]!.weight, 80)
  assert.equal(dumbbells.progression, 'double')
  const plank = swapped(bench!, { id: 'plank', name: 'Plank', tracking: 'duration' }, false)
  assert.equal(dumbbells.note, undefined)
  assert.equal(dumbbells.picture, undefined, 'another one never keeps the photo of what it replaced')
  assert.equal(plank.note, 'Seat 4')
  assert.deepEqual(toDraft([plank])[0]!.sets, [{ type: 'normal' }])
  assert.equal(plank.progression, undefined)
  assert.ok(takesSetsOf('weight_reps', 'bodyweight_reps'))
  assert.ok(!takesSetsOf('bodyweight_reps', 'weight_reps'))
})
