import type { Api, ExerciseInList, Muscle } from '../data/types'
import { MUSCLES } from '../data/types'
import { useWords } from '../texts'
import { Icon } from './Icon'
import { useAnswer } from './parts'

/** The exercises that go by [text], the best match first, or all as they come as long as there's none. */
export function useFound(api: Api, exercises: ExerciseInList[], text: string): ExerciseInList[] {
  const asked = text.trim()
  const found = useAnswer(api, async (api) => (asked ? (await api.found(asked)).ids : undefined), asked)?.answer
  if (!asked || !found) return exercises
  const byId = new Map(exercises.map((one) => [one.id, one]))
  return found.flatMap((id) => byId.get(id) ?? [])
}

export function Search(props: { value: string; onChange: (text: string) => void; isFirst?: boolean }) {
  const { t } = useWords()
  return (
    <label className="search">
      <Icon name="search" />
      <input
        type="search"
        placeholder={t.exercises.search}
        aria-label={t.exercises.search}
        value={props.value}
        data-first={props.isFirst || undefined}
        onChange={(event) => props.onChange(event.target.value)}
      />
    </label>
  )
}

export function MuscleSelect({ value, onChange }: { value: Muscle | ''; onChange: (muscle: Muscle | '') => void }) {
  const { t } = useWords()
  return (
    <select
      aria-label={t.exercises.anyMuscle}
      value={value}
      onChange={(event) => onChange(event.target.value as Muscle | '')}
    >
      <option value="">{t.exercises.anyMuscle}</option>
      {MUSCLES.map((one) => (
        <option key={one} value={one}>
          {t.muscle[one]}
        </option>
      ))}
    </select>
  )
}
