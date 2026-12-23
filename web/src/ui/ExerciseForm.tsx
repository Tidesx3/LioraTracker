import { useState } from 'react'
import {
  type Api,
  type Changed,
  type Equipment,
  type ExerciseInList,
  type ExercisePage,
  type Muscle,
  MUSCLES,
  type Tracking,
} from '../data/types'
import { MOST_REST, useWords } from '../texts'
import { Dialog } from './Dialog'
import { Field, FigureInput, Notes } from './fields'
import { useHands } from './Hands'

const TRACKINGS: Tracking[] = [
  'weight_reps',
  'bodyweight_reps',
  'weighted_bodyweight',
  'assisted_bodyweight',
  'duration',
  'duration_weight',
  'distance_duration',
  'weight_distance',
]
/** Those that need no equipment of their own to be chosen. */
const WITHOUT_LOAD: Tracking[] = ['bodyweight_reps', 'duration', 'distance_duration']

/**
 * An exercise's own values: its note, rests and step for any, and for the user's own ones also what it is. Without an
 * [exercise] it makes one.
 */
export function ExerciseForm(props: {
  api: Api
  exercise?: ExercisePage
  /** What a new one is called to begin with. */
  name?: string
  onClose: () => void
  onSaved?: (exercise: ExerciseInList) => void
}) {
  const { exercise } = props
  const words = useWords()
  const { t } = words
  const hands = useHands()
  const isOwn = !exercise || exercise.own
  const hasSets = exercise !== undefined && exercise.sessions.length > 0
  const [name, setName] = useState(exercise?.name ?? props.name ?? '')
  const [tracking, setTracking] = useState<Tracking>(exercise?.tracking ?? 'weight_reps')
  const [equipment, setEquipment] = useState<Equipment>(exercise?.equipment ?? 'barbell')
  const [muscles, setMuscles] = useState(() => ({
    primary: exercise?.primary ?? [],
    secondary: exercise?.secondary ?? [],
  }))
  const [note, setNote] = useState(exercise?.note ?? '')
  const [rest, setRest] = useState(exercise?.rest)
  const [warmupRest, setWarmupRest] = useState(exercise?.warmupRest)
  const [loadStep, setLoadStep] = useState(exercise?.loadStep)
  const [isBusy, setBusy] = useState(false)

  const save = async () => {
    setBusy(true)
    const step = loadStep === undefined ? undefined : words.sentWeight(loadStep)
    const definition = {
      name,
      tracking,
      equipment,
      primaryMuscles: muscles.primary,
      secondaryMuscles: muscles.secondary,
    }
    let done: Changed | undefined
    if (exercise) {
      const own = {
        note: note.trim() || null,
        rest: rest ?? null,
        warmupRest: warmupRest ?? null,
        loadStep: step ?? null,
      }
      done = await hands.change(
        'edit_exercise',
        // The measure can't change once sets are logged, not even to the one it has.
        {
          exercise: exercise.id,
          ...own,
          ...(exercise.own && { ...definition, tracking: hasSets ? undefined : tracking }),
        },
        t.saved,
      )
    } else {
      const own = { note: note.trim() || undefined, rest, warmupRest, loadStep: step }
      done = await hands.change('create_exercise', { ...definition, ...own }, t.exercises.made(name.trim()))
    }
    setBusy(false)
    if (!done) return
    props.onSaved?.({
      id: exercise?.id ?? done.id!,
      name: name.trim(),
      primary: muscles.primary,
      tracking,
      equipment,
      own: isOwn,
      hidden: false,
      sessions: 0,
    })
    props.onClose()
  }

  const toggle = (muscle: Muscle) =>
    // Once for a muscle it's for, twice for one that helps, three times for neither.
    setMuscles(({ primary, secondary }) => {
      const others = {
        primary: primary.filter((one) => one !== muscle),
        secondary: secondary.filter((one) => one !== muscle),
      }
      if (primary.includes(muscle)) return { ...others, secondary: [...others.secondary, muscle] }
      return secondary.includes(muscle) ? others : { ...others, primary: [...others.primary, muscle] }
    })
  const time = words.typeTime(MOST_REST)
  const usual = (seconds: number | undefined) =>
    seconds ? t.exercises.usual(words.clock(seconds)) : t.exercises.usualRest
  return (
    <Dialog
      title={exercise ? exercise.name : t.exercises.new}
      onClose={props.onClose}
      onDone={() => void save()}
      isWide
      actions={
        <>
          <button type="button" className="plain" onClick={props.onClose}>
            {t.cancel}
          </button>
          <button type="submit" className="main-action" disabled={isBusy}>
            {exercise ? t.save : t.create}
          </button>
        </>
      }
    >
      <div className="form">
        {isOwn && (
          <>
            <Field label={t.name} className="is-whole">
              <input
                className="input"
                required
                maxLength={120}
                value={name}
                data-first={!exercise || undefined}
                onChange={(event) => setName(event.target.value)}
              />
            </Field>
            <Field label={t.exercises.tracking} hint={hasSets ? t.exercises.trackingLocked : t.trackingHint[tracking]}>
              <select
                value={tracking}
                disabled={hasSets}
                onChange={(event) => {
                  const next = event.target.value as Tracking
                  setTracking(next)
                  if (!exercise && WITHOUT_LOAD.includes(next)) setEquipment('bodyweight')
                }}
              >
                {TRACKINGS.map((one) => (
                  <option key={one} value={one}>
                    {t.tracking[one]}
                  </option>
                ))}
              </select>
            </Field>
            <Field label={t.exercises.equipment}>
              <select value={equipment} onChange={(event) => setEquipment(event.target.value as Equipment)}>
                {Object.entries(t.equipment).map(([key, label]) => (
                  <option key={key} value={key}>
                    {label}
                  </option>
                ))}
              </select>
            </Field>
            <fieldset className="is-whole muscle-choice">
              <legend>
                {t.exercises.muscles} <small>{t.exercises.musclesHint}</small>
              </legend>
              <div className="chips">
                {MUSCLES.map((muscle) => {
                  const part = muscles.primary.includes(muscle)
                    ? 'is-primary'
                    : muscles.secondary.includes(muscle)
                      ? 'is-secondary'
                      : ''
                  return (
                    <button
                      key={muscle}
                      type="button"
                      className={`chip ${part}`}
                      aria-pressed={part !== ''}
                      onClick={() => toggle(muscle)}
                    >
                      {t.muscle[muscle]}
                      {part && (
                        <span className="sr-only">{part === 'is-primary' ? t.exercises.main : t.exercises.helps}</span>
                      )}
                    </button>
                  )
                })}
              </div>
            </fieldset>
          </>
        )}
        <Field label={t.exercises.note} hint={t.exercises.noteHint} className="is-whole">
          <Notes
            value={note}
            placeholder={t.exercises.notePlaceholder}
            onChange={(event) => setNote(event.target.value)}
          />
        </Field>
        <Field label={t.edit.rest} hint={t.exercises.restHint}>
          <FigureInput {...time} value={rest} onChange={setRest} placeholder={usual(exercise?.usualRest)} />
        </Field>
        <Field label={t.exercises.warmupRest}>
          <FigureInput
            {...time}
            value={warmupRest}
            onChange={setWarmupRest}
            placeholder={usual(exercise?.usualWarmupRest)}
          />
        </Field>
        <Field label={`${t.exercises.loadStep} (${words.units.weight})`} hint={t.exercises.loadStepHint}>
          <FigureInput
            {...words.typeWeight()}
            value={loadStep}
            onChange={setLoadStep}
            placeholder={t.exercises.gymStep}
          />
        </Field>
      </div>
    </Dialog>
  )
}
