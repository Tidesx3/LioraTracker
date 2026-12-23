import { useId } from 'react'
import type { Muscle, MuscleSets } from '../data/types'
import { useWords } from '../texts'

// The app's body, drawn from the same shapes (BodyHeatmap.kt in core/ui) in a 200 by 400 box.

/** 5 hard sets a week start to count, 10 or more are the usual dose for growth. */
export type Load = 'none' | 'light' | 'moderate' | 'full'
export const loadOf = (sets = 0): Load => (sets <= 0 ? 'none' : sets < 5 ? 'light' : sets < 10 ? 'moderate' : 'full')

interface Part {
  muscle?: Muscle
  path: string
  isMirrored: boolean
}
type Two = [number, number]

/** An almond from one point down to another, bulging out by the given widths on its left and right. */
function leaf(ax: number, ay: number, bx: number, by: number, left: Two, right: Two, along: Two = [0.2, 0.8]): string {
  const [x, y] = [bx - ax, by - ay]
  // A cubic curve bulges out 3/4 as far as its control points.
  const reach = 4 / 3 / Math.hypot(x, y)
  const point = (at: number, width: number) =>
    `${(ax + x * at - y * reach * width).toFixed(2)} ${(ay + y * at + x * reach * width).toFixed(2)}`
  return (
    `M ${ax} ${ay} C ${point(along[0], left[0])} ${point(along[1], left[1])} ${bx} ${by} ` +
    `C ${point(along[1], -right[1])} ${point(along[0], -right[0])} ${ax} ${ay} Z`
  )
}

const roundRect = (left: number, top: number, right: number, bottom: number, r: number) =>
  `M ${left + r} ${top} H ${right - r} A ${r} ${r} 0 0 1 ${right} ${top + r} V ${bottom - r} A ${r} ${r} 0 0 1 ${right - r} ${bottom} ` +
  `H ${left + r} A ${r} ${r} 0 0 1 ${left} ${bottom - r} V ${top + r} A ${r} ${r} 0 0 1 ${left + r} ${top} Z`

const both = (muscle: Muscle | undefined, path: string): Part[] => [
  { muscle, path, isMirrored: false },
  { muscle, path, isMirrored: true },
]
const middle = (muscle: Muscle | undefined, path: string): Part[] => [{ muscle, path, isMirrored: false }]

const HEAD =
  'M 100 14 C 110 14 116 21 116 31 C 118 32 118 40 116 43 C 115 50 108 58 100 58 C 92 58 85 50 84 43 C 82 40 82 32 84 31 C 84 21 90 14 100 14 Z'
const HALF_OUTLINE =
  'M 100 14 C 90 14 84 21 84 31 C 82 32 82 40 84 43 C 85 47 88 51 91 53 C 91 58 90 61 88 63 ' +
  'C 82 68 72 72 62 76 C 50 79 43 86 42 96 C 41 104 40 108 38 114 C 36 122 34 130 33 140 ' +
  'C 27 148 21 160 19 172 C 18 178 18 183 18 188 ' +
  'C 14 192 10 197 8 202 C 7 205 9 207 11 205 C 13 202 15 200 16 201 ' +
  'C 15 207 14 213 14 218 C 14 220 16 221 17 219 C 17.5 214 18 211 18.5 209 ' +
  'C 18.5 214 18.5 219 19 222 C 19.5 224 21.5 224 22 222 C 22 217 22 212 22 209 ' +
  'C 22.5 213 23 217 23.5 220 C 24 222 26 222 26 220 C 26 216 26 211 25.5 208 ' +
  'C 26.5 211 27.5 214 28 216 C 28.5 218 30.5 217 30 215 C 29.5 210 29.5 204 29 198 ' +
  'L 28 191 C 34 182 44 168 48 156 C 50 150 51 144 52 139 C 56 130 59 120 61 110 ' +
  'C 63 124 65 142 68 158 C 69 168 67 178 63 186 C 59 198 56 212 56 226 C 56 242 59 258 61 270 ' +
  'C 57 284 54 298 55 314 C 56 330 61 342 64 352 ' +
  'C 63 360 60 366 57 371 C 54 376 53 382 56 385 C 59 388 66 388 72 387 C 77 386 80 384 80 380 ' +
  'C 80 372 78 362 77 354 C 79 340 83 322 84 306 ' +
  'C 85 294 86 284 87 274 C 89 256 92 236 94 222 C 96 214 98 208 100 206 Z'
const DELTOID = 'M 70 80 C 60 74 46 78 42 90 C 39 100 40 108 42 113 C 50 107 58 97 64 90 C 68 86 71 83 70 80 Z'
const HAND = 'M 8 187 L 34 191 L 34 232 L 0 232 L 0 194 Z'
const FOOT = 'M 60 353 C 66 349 74 350 79 355 L 84 392 L 50 392 Z'

const FRONT: Part[] = [
  ...both('traps', 'M 100 58 L 88 58 C 82 66 70 72 56 74 L 56 84 L 100 84 Z'),
  ...middle('neck', 'M 86 48 C 88 60 93 72 100 82 C 107 72 112 60 114 48 Z'),
  ...middle(undefined, HEAD),
  ...both('shoulders', DELTOID),
  ...both('chest', 'M 100 85 C 94 82 84 81 74 82 C 65 83 60 89 59 97 C 58 106 63 114 72 117 C 82 120 94 119 100 117 Z'),
  ...both('lats', 'M 56 104 C 62 110 67 120 70 134 L 56 134 Z'),
  ...both(undefined, leaf(63, 116, 80, 127, [1, 1], [6, 4], [0.15, 0.8])),
  ...both('abdominals', leaf(70, 129, 81, 184, [12, 12], [3, 4], [0.1, 0.9])),
  ...both('abdominals', roundRect(84, 120, 100, 132, 4)),
  ...both('abdominals', roundRect(83.5, 134, 100, 146.5, 4)),
  ...both('abdominals', roundRect(83, 148.5, 100, 161, 4)),
  ...both('abdominals', 'M 100 163 L 100 202 C 95 198 90 190 87 182 C 84 175 83 169 83 166 C 83 164 84 163 86 163 Z'),
  ...both('triceps', leaf(44, 108, 36, 142, [6, 6], [3, 3], [0.1, 0.9])),
  ...both('biceps', leaf(56, 106, 46, 144, [12, 10], [12, 9], [0.08, 0.92])),
  ...both('forearms', leaf(36, 140, 19, 186, [10, 4], [6, 2], [0.15, 0.75])),
  ...both('forearms', leaf(50, 144, 25, 190, [7, 3], [10, 4], [0.15, 0.8])),
  ...both(undefined, HAND),
  ...both('adductors', 'M 100 207 C 92 202 82 196 74 192 L 80 230 C 84 244 86 256 88 272 L 100 272 Z'),
  ...both('abductors', leaf(64, 186, 58, 244, [10, 6], [4, 3], [0.15, 0.8])),
  ...both('quadriceps', leaf(66, 210, 69, 264, [14, 10], [7, 6], [0.2, 0.85])),
  ...both('quadriceps', leaf(72, 185, 74, 252, [11, 6], [13, 6], [0.25, 0.8])),
  ...both('quadriceps', leaf(85, 220, 80, 270, [9, 9], [9, 10], [0.2, 0.92])),
  ...both(undefined, leaf(77, 262, 77, 290, [8, 7], [8, 7], [0.1, 0.9])),
  ...both('calves', leaf(63, 276, 64, 344, [10, 8], [5, 4])),
  ...both(undefined, leaf(68, 284, 72, 352, [5, 4], [6, 3])),
  ...both('calves', leaf(80, 282, 77, 342, [5, 3], [12, 8], [0.25, 0.75])),
  ...both(undefined, FOOT),
]

const BACK: Part[] = [
  ...middle('neck', 'M 84 46 L 116 46 L 116 70 L 84 70 Z'),
  ...middle(undefined, HEAD),
  ...both('lower_back', 'M 100 120 L 100 182 C 96 184 90 182 87 176 C 85 166 87 154 91 146 C 95 138 98 130 100 120 Z'),
  ...both(
    'traps',
    'M 100 46 C 97 58 90 64 84 67 C 76 71 66 74 56 76 L 58 80 C 70 82 82 84 88 86 C 92 104 96 128 100 150 Z',
  ),
  ...both('traps', 'M 100 94 C 95 91 91 89 87 87 C 91 104 96 128 100 150 Z'),
  ...both('shoulders', DELTOID),
  ...both('lats', 'M 56 108 C 68 114 82 114 92 110 C 95 124 92 142 83 158 C 74 150 64 140 56 132 Z'),
  ...both(
    'middle_back',
    'M 86 88 C 90 96 86 106 80 110 C 72 114 63 110 61 102 C 60 94 66 87 74 86 C 79 85 84 86 86 88 Z',
  ),
  ...both('triceps', leaf(44, 110, 38, 148, [8, 7], [5, 4], [0.1, 0.9])),
  ...both('triceps', leaf(53, 103, 50, 148, [10, 8], [11, 8], [0.1, 0.9])),
  ...both(undefined, leaf(44, 143, 44, 153, [5, 5], [5, 5], [0, 1])),
  ...both('forearms', leaf(37, 148, 19, 186, [10, 4], [6, 2], [0.15, 0.75])),
  ...both('forearms', leaf(49, 150, 25, 190, [7, 3], [10, 4], [0.15, 0.8])),
  ...both(undefined, HAND),
  ...both('adductors', 'M 100 214 C 96 216 92 222 90 230 C 89 244 90 256 92 270 L 100 270 Z'),
  ...both(undefined, leaf(59, 212, 62, 268, [8, 6], [2, 2])),
  ...both('hamstrings', leaf(68, 214, 71, 274, [10, 8], [8, 6], [0.1, 0.85])),
  ...both('hamstrings', leaf(82, 216, 79, 274, [8, 6], [9, 6], [0.1, 0.85])),
  ...both('abductors', 'M 54 168 C 62 166 70 168 75 172 C 68 177 63 185 61 196 L 54 196 Z'),
  ...both(
    'glutes',
    'M 100 178 C 96 170 86 166 78 167 C 68 168 62 178 62 192 C 62 206 68 216 80 219 C 88 221 95 219 100 216 Z',
  ),
  ...both(undefined, leaf(76, 266, 76, 292, [7, 6], [7, 6], [0.1, 0.9])),
  ...both(undefined, leaf(62, 318, 68, 354, [5, 2], [2, 1])),
  ...both(undefined, leaf(80, 320, 74, 354, [2, 1], [5, 2])),
  ...both('calves', leaf(70, 276, 63, 326, [13, 12], [6, 6], [0.15, 0.85])),
  ...both('calves', leaf(80, 284, 80, 330, [6, 5], [10, 8], [0.15, 0.85])),
  ...both(undefined, FOOT),
]

const MIRROR = 'translate(200 0) scale(-1 1)'

/** The whole outline, for a photo that isn't there. */
export function Silhouette() {
  return (
    <g>
      <path d={HALF_OUTLINE} />
      <path d={HALF_OUTLINE} transform={MIRROR} />
    </g>
  )
}

export function BodyView(props: { view: 'front' | 'back'; sets: MuscleSets; highlighted?: Muscle }) {
  const { t, number } = useWords()
  const outline = useId()
  return (
    <svg className="body-view" viewBox="0 10 200 380" aria-hidden="true">
      <clipPath id={outline}>
        <path d={HALF_OUTLINE} />
        <path d={HALF_OUTLINE} transform={MIRROR} />
      </clipPath>
      <g clipPath={`url(#${outline})`}>
        <rect y="10" width="200" height="380" className="load-none" />
        {(props.view === 'front' ? FRONT : BACK).map((part, nth) => (
          <path
            key={nth}
            d={part.path}
            transform={part.isMirrored ? MIRROR : undefined}
            className={`muscle load-${loadOf(part.muscle && props.sets[part.muscle])} ${
              props.highlighted && props.highlighted !== part.muscle ? 'is-dimmed' : ''
            }`}
          >
            {part.muscle && (
              <title>{`${t.muscle[part.muscle]}: ${t.sets(props.sets[part.muscle] ?? 0, number(props.sets[part.muscle] ?? 0))}`}</title>
            )}
          </path>
        ))}
      </g>
    </svg>
  )
}

export function BodyFigure({ sets, highlighted }: { sets: MuscleSets; highlighted?: Muscle }) {
  return (
    <div className="body-figure">
      <BodyView view="front" sets={sets} highlighted={highlighted} />
      <BodyView view="back" sets={sets} highlighted={highlighted} />
    </div>
  )
}

export function LoadLegend() {
  return (
    <ul className="legend" aria-hidden="true">
      {(
        [
          ['none', '0'],
          ['light', '1–4'],
          ['moderate', '5–9'],
          ['full', '10+'],
        ] as const
      ).map(([load, text]) => (
        <li key={load}>
          <i className={`load-${load}`} />
          {text}
        </li>
      ))}
    </ul>
  )
}
