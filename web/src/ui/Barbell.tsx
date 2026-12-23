import type { WeightUnit } from '../data/types'
import { useWords } from '../texts'

const HEIGHTS: [weight: number, height: number, width: number][] = [
  [20, 92, 13],
  [15, 78, 12],
  [10, 64, 11],
  [5, 50, 9],
  [2.5, 40, 7],
  [0, 32, 6],
]

/** The bar as it has to be loaded, plates biggest first and named as the gym's are: 45 lb ones stay 45 lb. */
export function Barbell({ plates, unit }: { plates: number[]; unit: WeightUnit }) {
  const { t, plain, weight } = useWords()
  const text =
    plates.length === 0
      ? t.overview.barOnly
      : t.overview.plates(plates.map((plate) => plain(weight(plate, unit))).join(' + '))
  let at = 118
  const drawn = plates.map((plate) => {
    const [, height, width] = HEIGHTS.find(([least]) => plate >= least)!
    const x = at
    at += width + 2.5
    return { plate, height, width, x }
  })
  const side = drawn.map(({ x, height, width }, nth) => (
    <rect key={nth} className="plate" x={x} y={50 - height / 2} width={width} height={height} rx={4} />
  ))
  return (
    <figure className="barbell">
      <svg viewBox="-232 0 464 100" aria-hidden="true">
        <rect className="bar" x="-118" y="47" width="236" height="6" rx="3" />
        {[1, -1].map((direction) => (
          <g key={direction} transform={`scale(${direction} 1)`}>
            <rect className="sleeve" x="110" y="44" width="116" height="12" rx="3" />
            <rect className="collar" x="107" y="38" width="7" height="24" rx="2.5" />
            {side}
          </g>
        ))}
      </svg>
      <figcaption>{text}</figcaption>
    </figure>
  )
}
