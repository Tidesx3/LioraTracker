import { useState } from 'react'
import {
  added,
  type EntryEdit,
  linkedWithNext,
  moved,
  replaced,
  settled,
  swapped,
  unlinked,
  without,
  withWarmups,
} from '../data/editing'
import type { Api, ExerciseInList } from '../data/types'
import { MOST_REST, useWords } from '../texts'
import { ExercisePicker } from './ExercisePicker'
import { Unlucky } from './Lost'
import { FigureInput, Notes } from './fields'
import { useHands } from './Hands'
import { Icon } from './Icon'
import { Menu } from './Menu'
import { Chip, ExerciseTile } from './parts'
import { SetTable } from './SetTable'
import { useSorting } from './sorting'

type Kind = 'routine' | 'workout'

/** The exercises of a routine or a workout: which, in what order, and their sets. */
export function EntriesEditor(props: {
  api: Api
  kind: Kind
  entries: EntryEdit[]
  /** The routine a workout followed, whose last time counts. */
  routine?: string
  onChange: (change: (entries: EntryEdit[]) => EntryEdit[]) => void
}) {
  const { t } = useWords()
  const { api, kind, entries, onChange } = props
  const [picking, setPicking] = useState<'more' | number>()
  const sorting = useSorting<HTMLOListElement>(entries.length, (from, to) =>
    onChange((now) => settled(moved(now, from, to))),
  )

  const add = async (exercises: ExerciseInList[]) => {
    setPicking(undefined)
    // A workout starts from what was done last time, as on the phone.
    const sets = await Promise.all(
      exercises.map((one) =>
        kind === 'workout' && one.sessions > 0
          ? api.lastSets(one.id, props.routine).then(
              (last) => last?.sets,
              () => undefined,
            )
          : undefined,
      ),
    )
    onChange((now) => [...now, ...exercises.map((one, nth) => added(one, sets[nth]))])
  }
  return (
    <>
      <ol ref={sorting.list} className={`entries ${sorting.isSorting ? 'is-sorting' : ''}`}>
        {entries.map((entry, nth) => (
          <li key={entry.key} className={sorting.nameOf(nth)} style={sorting.styleOf(nth)}>
            <Entry
              api={api}
              kind={kind}
              entry={entry}
              handle={sorting.handle(nth, entry.name)}
              isLinked={entry.superset !== undefined && entries[nth + 1]?.superset === entry.superset}
              isLast={nth === entries.length - 1}
              onEdit={(change) => onChange((now) => replaced(now, nth, change(now[nth]!)))}
              onLink={() => onChange((now) => linkedWithNext(now, nth))}
              onUnlink={() => onChange((now) => unlinked(now, nth))}
              onSwap={() => setPicking(nth)}
              onRemove={() => onChange((now) => settled(without(now, nth)))}
            />
          </li>
        ))}
      </ol>
      <button type="button" className="add-exercise" onClick={() => setPicking('more')}>
        <Icon name="add" />
        {t.edit.addExercises}
      </button>
      {/* What was typed is still there when the exercises can't be had. */}
      <Unlucky texts={t} api={api} isLost={false}>
        {picking === 'more' && (
          <ExercisePicker
            api={api}
            title={t.edit.addExercises}
            onPicked={(exercises) => void add(exercises)}
            onClose={() => setPicking(undefined)}
          />
        )}
        {typeof picking === 'number' && (
          <ExercisePicker
            api={api}
            title={t.edit.swapFor(entries[picking]!.name)}
            isSingle
            insteadOf={{ id: entries[picking]!.exerciseId, tracking: entries[picking]!.tracking }}
            onPicked={([exercise]) => {
              onChange((now) => replaced(now, picking, swapped(now[picking]!, exercise!, kind === 'routine')))
              setPicking(undefined)
            }}
            onClose={() => setPicking(undefined)}
          />
        )}
      </Unlucky>
    </>
  )
}

function Entry(props: {
  api: Api
  kind: Kind
  entry: EntryEdit
  handle: React.ReactNode
  isLinked: boolean
  isLast: boolean
  onEdit: (change: (entry: EntryEdit) => EntryEdit) => void
  onLink: () => void
  onUnlink: () => void
  onSwap: () => void
  onRemove: () => void
}) {
  const words = useWords()
  const { t } = words
  const hands = useHands()
  const { entry, kind } = props
  const isPlan = kind === 'routine'
  const [hasEffort, setEffort] = useState(() => entry.sets.some((set) => set.rpe !== undefined))
  const canProgress = entry.tracking === 'weight_reps' || entry.tracking === 'weighted_bodyweight'
  const working = entry.sets.filter((set) => set.type !== 'warmup')
  const hasRanges =
    working.length > 0 && working.every((set) => set.minReps !== undefined && (set.maxReps ?? 0) > set.minReps)
  const heaviest = Math.max(0, ...working.map((set) => set.weight ?? 0))
  const canWarmUp = heaviest > 0 && entry.tracking === 'weight_reps'

  const warmUp = async () => {
    try {
      const ramp = await props.api.warmups(entry.exerciseId, heaviest)
      if (!ramp || ramp.sets.length === 0) return hands.say(t.edit.noWarmups)
      props.onEdit((now) => ({ ...now, sets: withWarmups(now.sets, ramp.sets) }))
    } catch {
      hands.say(t.declined.lost)
    }
  }
  return (
    <section className={`pane entry ${props.isLinked ? 'is-linked' : ''}`} aria-label={entry.name}>
      <header>
        {props.handle}
        <ExerciseTile name={entry.name} picture={entry.picture} />
        <div className="row-text">
          <h3>{entry.name}</h3>
          <small>{words.sets(working.length)}</small>
        </div>
        {entry.superset && <Chip tone="accent">{t.history.superset(entry.superset)}</Chip>}
        <Menu
          label={t.more}
          items={[
            { icon: 'swap_horiz', label: t.edit.swap, onPick: props.onSwap },
            !props.isLast && !props.isLinked && { icon: 'link', label: t.edit.link, onPick: props.onLink },
            entry.superset !== undefined && { icon: 'remove', label: t.edit.unlink, onPick: props.onUnlink },
            !hasEffort && { icon: 'monitoring', label: t.edit.effort, onPick: () => setEffort(true) },
            { icon: 'delete', label: t.edit.removeExercise, onPick: props.onRemove, isDangerous: true },
          ]}
        />
      </header>
      <div className="entry-body">
        <SetTable
          sets={entry.sets}
          tracking={entry.tracking}
          isPlan={isPlan}
          hasEffort={hasEffort}
          onChange={(sets) => props.onEdit((now) => ({ ...now, sets }))}
        />
        <footer>
          {canWarmUp && (
            <button type="button" className="chip-button" onClick={() => void warmUp()}>
              <Icon name="trending_up" size={18} />
              {t.edit.warmups}
            </button>
          )}
          {isPlan && canProgress && (
            <button
              type="button"
              className="chip-button"
              aria-pressed={entry.progression !== undefined}
              onClick={() =>
                props.onEdit((now) => ({ ...now, progression: now.progression ? undefined : ('double' as const) }))
              }
            >
              <Icon name={entry.progression ? 'check' : 'monitoring'} size={18} />
              {t.edit.double}
            </button>
          )}
          {isPlan && (
            <label className="rest">
              <Icon name="timer" size={18} />
              <span>{t.edit.rest}</span>
              <FigureInput
                {...words.typeTime(MOST_REST)}
                value={entry.rest}
                placeholder={t.edit.usual}
                onChange={(rest) => props.onEdit((now) => ({ ...now, rest }))}
              />
            </label>
          )}
        </footer>
        {entry.progression && (
          <p className={`hint ${hasRanges ? '' : 'is-missing'}`}>{hasRanges ? t.edit.doubleBody : t.edit.needsRange}</p>
        )}
        <Notes
          aria-label={isPlan ? t.edit.routineNote : t.edit.dayNote}
          placeholder={isPlan ? t.edit.routineNote : t.edit.dayNote}
          value={entry.note ?? ''}
          onChange={(event) => {
            const note = event.target.value || undefined
            props.onEdit((now) => ({ ...now, note }))
          }}
        />
      </div>
    </section>
  )
}
