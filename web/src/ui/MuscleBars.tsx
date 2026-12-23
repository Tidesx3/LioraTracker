import { MUSCLES, type Muscle, type MuscleSets } from '../data/types'
import { useWords } from '../texts'
import { loadOf } from './BodyFigure'

/** Sets per muscle, most first, each bar as long as its share of a full dose or of the most worked. */
export function MuscleBars(props: {
  sets: MuscleSets
  limit?: number
  onPoint?: (muscle: Muscle | undefined) => void
}) {
  const { t, number } = useWords()
  const worked = MUSCLES.filter((muscle) => (props.sets[muscle] ?? 0) > 0)
    .sort((a, b) => props.sets[b]! - props.sets[a]!)
    .slice(0, props.limit)
  const longest = Math.max(10, ...worked.map((muscle) => props.sets[muscle]!))
  return (
    <ul className="muscle-bars" onPointerLeave={() => props.onPoint?.(undefined)}>
      {worked.map((muscle) => {
        const sets = props.sets[muscle]!
        return (
          <li key={muscle} onPointerEnter={() => props.onPoint?.(muscle)}>
            <span>{t.muscle[muscle]}</span>
            <span className="track">
              <i className={`load-${loadOf(sets)}`} style={{ width: `${(sets / longest) * 100}%` }} />
            </span>
            <b>{number(sets)}</b>
          </li>
        )
      })}
    </ul>
  )
}
