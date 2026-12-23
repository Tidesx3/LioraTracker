import { useMemo, useState } from 'react'
import { type EntryEdit, toDraft, toEdit } from '../data/editing'
import type { Api, WorkoutDraft } from '../data/types'
import { goTo, link, moveOn } from '../router'
import { useWords } from '../texts'
import { DraftForm } from '../ui/DraftForm'
import { EntriesEditor } from '../ui/EntriesEditor'
import { Field, FigureInput, Notes } from '../ui/fields'
import { useHands } from '../ui/Hands'
import { Empty, Pane, useAnswer } from '../ui/parts'

/** Corrects the workout with [id], or adds one, from [routine] or from nothing. */
export function WorkoutForm({ api, id, routine }: { api: Api; id?: string; routine?: string }) {
  const { t } = useWords()
  const asked = useAnswer(api, (api) => (id ? api.workoutDraft(id) : api.newWorkout(routine)))
  // The first answer stays: what's typed isn't lost when the workout is deleted elsewhere meanwhile.
  const [draft, setDraft] = useState<WorkoutDraft>()
  if (!draft && asked?.answer) setDraft(asked.answer)
  if (draft) return <Editor api={api} draft={draft} />
  return (
    asked && (
      <Empty icon="history" title={id ? t.history.gone : t.routines.gone}>
        <a className="tonal" href={link('history')}>
          {t.all}
        </a>
      </Empty>
    )
  )
}

function Editor({ api, draft }: { api: Api; draft: WorkoutDraft }) {
  const words = useWords()
  const { t } = words
  const hands = useHands()
  const [first] = useState(() => ({ ...draft, exercises: toEdit(draft.exercises) }))
  const [workout, setWorkout] = useState(first)
  const isNew = draft.id === undefined
  const toSend = useMemo(
    () => ({
      ...workout,
      // A set with nothing in it wasn't done.
      exercises: toDraft(workout.exercises).map((entry) => ({
        ...entry,
        sets: entry.sets.filter(
          ({ id, type: _, ...values }) => id ?? Object.values(values).some((one) => one !== undefined),
        ),
      })),
    }),
    [workout],
  )
  const hasSets = toSend.exercises.some((entry) => entry.sets.length > 0)
  return (
    <DraftForm
      title={isNew ? t.history.add : t.history.correct}
      isChanged={workout !== first}
      missing={hasSets ? undefined : t.history.needsSet}
      onSave={(force) => hands.attempt('save_workout', { workout: toSend, force }, isNew ? t.history.added : t.saved)}
      onSaved={(id) => moveOn(link('history', id))}
      onCancel={() => goTo(link('history', draft.id))}
    >
      <Pane>
        <div className="form">
          <Field label={t.name}>
            <input
              className="input"
              maxLength={120}
              placeholder={t.workout}
              value={workout.name ?? ''}
              onChange={(event) => setWorkout({ ...workout, name: event.target.value || undefined })}
            />
          </Field>
          <Field label={t.history.start}>
            <input
              className="input"
              type="datetime-local"
              required
              max={`${words.today}T23:59`}
              value={workout.start}
              onChange={(event) => setWorkout({ ...workout, start: event.target.value })}
            />
          </Field>
          <Field label={`${t.stat.duration} (${t.minutes})`}>
            <FigureInput
              {...words.typeMinutes()}
              required
              inputMode="numeric"
              value={workout.minutes}
              onChange={(minutes) => setWorkout((now) => ({ ...now, minutes: minutes ?? now.minutes }))}
            />
          </Field>
          <Field label={t.note} className="is-whole">
            <Notes
              value={workout.notes ?? ''}
              placeholder={t.history.notePlaceholder}
              onChange={(event) => setWorkout({ ...workout, notes: event.target.value || undefined })}
            />
          </Field>
        </div>
      </Pane>
      <EntriesEditor
        api={api}
        kind="workout"
        routine={workout.routine}
        entries={workout.exercises}
        onChange={(change: (entries: EntryEdit[]) => EntryEdit[]) =>
          setWorkout((now) => ({ ...now, exercises: change(now.exercises) }))
        }
      />
    </DraftForm>
  )
}
