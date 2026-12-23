import { useState } from 'react'
import { takesSetsOf } from '../data/editing'
import type { Api, ExerciseInList, Muscle, Tracking } from '../data/types'
import { useWords } from '../texts'
import { Dialog } from './Dialog'
import { ExerciseForm } from './ExerciseForm'
import { MuscleSelect, Search, useFound } from './Find'
import { Icon } from './Icon'
import { Empty, ExerciseTile, useAnswer } from './parts'

/** As many as anyone looks through before typing another word. */
const SHOWN = 80
const NONE: ExerciseInList[] = []

/** Chooses exercises, one or several in the order they're picked, and makes one where there's none. */
export function ExercisePicker(props: {
  api: Api
  title: string
  isSingle?: boolean
  /** The one it's to take the place of, and whether only those will do that its sets fit. */
  insteadOf?: { id: string; tracking: Tracking; isStrict?: boolean }
  onPicked: (exercises: ExerciseInList[]) => void
  onClose: () => void
}) {
  const { t, recentDayInside } = useWords()
  const all = useAnswer(props.api, (api) => api.exercises())?.answer
  const [text, setText] = useState('')
  const [muscle, setMuscle] = useState<Muscle | ''>('')
  const [picked, setPicked] = useState<ExerciseInList[]>([])
  const [isMaking, setMaking] = useState(false)
  const { insteadOf } = props
  const wanted = text.trim()
  const found = useFound(props.api, all ?? NONE, text)
    .filter((one) => !muscle || one.primary.includes(muscle))
    .filter((one) => !one.hidden && one.id !== insteadOf?.id)
    .filter((one) => !insteadOf?.isStrict || takesSetsOf(one.tracking, insteadOf.tracking))
  // What's trained most is what's wanted most.
  if (!wanted) found.sort((a, b) => b.sessions - a.sessions)
  const pick = (exercise: ExerciseInList) => {
    if (props.isSingle) return props.onPicked([exercise])
    setPicked((before) =>
      before.some((one) => one.id === exercise.id)
        ? before.filter((one) => one.id !== exercise.id)
        : [...before, exercise],
    )
  }
  const isNew = wanted !== '' && !all?.some((one) => one.name.toLowerCase() === wanted.toLowerCase())
  if (isMaking) {
    return (
      <ExerciseForm
        api={props.api}
        name={wanted}
        onClose={() => setMaking(false)}
        onSaved={(exercise) => {
          setMaking(false)
          setText('')
          if (props.isSingle) props.onPicked([exercise])
          else setPicked((before) => [...before, exercise])
        }}
      />
    )
  }
  return (
    <Dialog
      title={props.title}
      onClose={props.onClose}
      isWide
      actions={
        !props.isSingle && (
          <button
            type="button"
            className="main-action"
            disabled={picked.length === 0}
            onClick={() => props.onPicked(picked)}
          >
            {t.edit.addPicked(picked.length)}
          </button>
        )
      }
    >
      <div className="picker">
        <div className="picker-find">
          {/* On a phone, its keyboard would be over the list. */}
          <Search value={text} onChange={setText} isFirst={matchMedia('(hover: hover)').matches} />
          <MuscleSelect value={muscle} onChange={setMuscle} />
        </div>
        {picked.length > 0 && (
          <p className="chips">
            {picked.map((one) => (
              <button key={one.id} type="button" className="chip chip-accent" onClick={() => pick(one)}>
                {one.name}
                <Icon name="close" size={16} />
              </button>
            ))}
          </p>
        )}
        <ul className="rows">
          {found.slice(0, SHOWN).map((one) => {
            const nth = picked.findIndex((other) => other.id === one.id)
            return (
              <li key={one.id}>
                <button
                  type="button"
                  className={`row ${nth >= 0 ? 'is-selected' : ''}`}
                  aria-pressed={props.isSingle ? undefined : nth >= 0}
                  onClick={() => pick(one)}
                >
                  {nth >= 0 ? (
                    <span className="tile tile-picked">{nth + 1}</span>
                  ) : (
                    <ExerciseTile name={one.name} picture={one.picture} />
                  )}
                  <span className="row-text">
                    <b>{one.name}</b>
                    <small>
                      {[
                        one.primary[0] && t.muscle[one.primary[0]],
                        one.lastDone
                          ? `${t.sessions(one.sessions)}, ${recentDayInside(one.lastDone)}`
                          : t.equipment[one.equipment],
                      ]
                        .filter(Boolean)
                        .join(' · ')}
                    </small>
                  </span>
                </button>
              </li>
            )
          })}
          {isNew && (
            <li>
              <button type="button" className="row" onClick={() => setMaking(true)}>
                <span className="tile">
                  <Icon name="add" />
                </span>
                <span className="row-text">
                  <b>{t.exercises.make(wanted)}</b>
                  <small>{t.exercises.makeBody}</small>
                </span>
              </button>
            </li>
          )}
        </ul>
        {all && found.length === 0 && !isNew && (
          <Empty icon="search" title={t.exercises.none} body={t.exercises.noneBody} />
        )}
      </div>
    </Dialog>
  )
}
