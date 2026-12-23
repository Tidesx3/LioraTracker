import type { KeyboardEvent } from 'react'
import { addSet, changeSet, COLUMNS, type SetEdit, type SetField, without } from '../data/editing'
import type { SetDraft, SetType, Tracking } from '../data/types'
import { type Typing, useWords } from '../texts'
import { FigureInput } from './fields'
import { Icon } from './Icon'

const TYPES: SetType[] = ['normal', 'warmup', 'drop', 'failure']

/** The sets of an exercise as a table to type in. Enter and the arrows go down a column, as in a spreadsheet. */
export function SetTable(props: {
  sets: SetEdit[]
  tracking: Tracking
  /** A routine plans ranges of reps; a workout knows how many they were. */
  isPlan: boolean
  hasEffort: boolean
  onChange: (sets: SetEdit[]) => void
}) {
  const words = useWords()
  const { t } = words
  const { sets, tracking, isPlan } = props
  const fields = [...COLUMNS[tracking], ...(props.hasEffort ? (['rpe'] as const) : [])]
  const change = (index: number, by: Partial<SetDraft>) => props.onChange(changeSet(sets, index, by, !isPlan))

  const heads: Record<SetField, string> = {
    weight:
      tracking === 'weighted_bodyweight'
        ? `+ ${words.units.weight}`
        : tracking === 'assisted_bodyweight'
          ? t.edit.help(words.units.weight)
          : words.units.weight,
    reps: t.reps(2),
    seconds: t.stat.time,
    meters: words.distanceUnit(tracking),
    rpe: 'RPE',
  }
  const typings: Record<Exclude<SetField, 'reps'>, Typing<number>> = {
    weight: words.typeWeight(),
    seconds: words.typeTime(),
    meters: words.typeDistance(tracking),
    rpe: words.typeEffort(),
  }
  const reps = words.typeReps(isPlan)
  let nth = 0
  return (
    <div className="set-table">
      <table>
        <thead>
          <tr>
            <th scope="col">{t.edit.set}</th>
            {fields.map((field) => (
              <th key={field} scope="col">
                {heads[field]}
              </th>
            ))}
            <th>
              <span className="sr-only">{t.edit.removeSet}</span>
            </th>
          </tr>
        </thead>
        <tbody onKeyDown={goDown}>
          {sets.map((set, index) => {
            if (set.type === 'normal') nth += 1
            const name = set.type === 'normal' ? String(nth) : t.setMark[set.type]
            const label = (field: SetField) => `${heads[field]}, ${t.edit.set} ${name}`
            return (
              <tr key={set.key} className={`is-${set.type}`}>
                <td>
                  <span className="set-mark">
                    <b aria-hidden="true">{name}</b>
                    <select
                      aria-label={`${t.edit.set} ${index + 1}`}
                      value={set.type}
                      onChange={(event) => change(index, { type: event.target.value as SetType })}
                    >
                      {TYPES.map((type) => (
                        <option key={type} value={type}>
                          {t.setType[type]}
                        </option>
                      ))}
                    </select>
                  </span>
                </td>
                {fields.map((field) => (
                  <td key={field}>
                    {field === 'reps' ? (
                      <FigureInput
                        {...reps}
                        data-column={field}
                        aria-label={label(field)}
                        // A range needs a dash, which the keypad for numbers may not have.
                        inputMode={isPlan ? 'text' : 'numeric'}
                        placeholder={isPlan ? '8–12' : '–'}
                        value={
                          set.minReps === undefined ? undefined : { min: set.minReps, max: set.maxReps ?? set.minReps }
                        }
                        onChange={(range) => change(index, { minReps: range?.min, maxReps: range?.max })}
                      />
                    ) : (
                      <FigureInput
                        {...typings[field]}
                        data-column={field}
                        aria-label={label(field)}
                        placeholder={field === 'seconds' ? '0:00' : '–'}
                        value={set[field]}
                        onChange={(value) => change(index, { [field]: value })}
                      />
                    )}
                  </td>
                ))}
                <td>
                  <button
                    type="button"
                    className="bare"
                    aria-label={`${t.edit.removeSet} ${name}`}
                    title={t.edit.removeSet}
                    onClick={() => props.onChange(without(sets, index))}
                  >
                    <Icon name="close" size={18} />
                  </button>
                </td>
              </tr>
            )
          })}
        </tbody>
      </table>
      <button type="button" className="add-set" onClick={() => props.onChange(addSet(sets))}>
        <Icon name="add" size={18} />
        {t.edit.addSet}
      </button>
    </div>
  )
}

const WAYS: Record<string, number> = { Enter: 1, ArrowDown: 1, ArrowUp: -1 }

function goDown(event: KeyboardEvent<HTMLElement>) {
  const { target } = event
  const way = WAYS[event.key]
  if (!way || !(target instanceof HTMLInputElement)) return
  event.preventDefault()
  const column = [...event.currentTarget.querySelectorAll<HTMLInputElement>(`[data-column=${target.dataset.column}]`)]
  const next = column[column.indexOf(target) + way]
  if (next) next.focus()
  else if (event.key === 'Enter') target.blur()
}
