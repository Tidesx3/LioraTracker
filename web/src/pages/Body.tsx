import { useState } from 'react'
import { LineChart, Sparkline } from '../charts/LineChart'
import { plusDays } from '../data/days'
import type { Api, DayValue, Measurement, Photo as PhotoTaken, Pose } from '../data/types'
import { type Figured, useWords } from '../texts'
import { Silhouette } from '../ui/BodyFigure'
import { useHands } from '../ui/Hands'
import { Menu } from '../ui/Menu'
import { Empty, Figure, Pane, Segments, useAnswer } from '../ui/parts'
import { MeasureForm, PhotoForm, PhotoPicker } from './BodyForms'
import { averageOf } from './Overview'

const RANGES = { quarter: 91, half: 182, all: Infinity }

export function Body({ api }: { api: Api }) {
  const { t } = useWords()
  const body = useAnswer(api, (api) => api.body())?.answer
  const [isMeasuring, setMeasuring] = useState(false)
  const [file, setFile] = useState<File>()
  if (!body) return null
  const weights = body.measurements.find((one) => one.what === 'bodyweight')?.days
  const measured = body.measurements.filter((one) => one.what !== 'bodyweight')
  return (
    <div className="body-page">
      <header className="page-head with-actions">
        <h1>{t.body.title}</h1>
        <PhotoPicker label={t.body.addPhoto} onPicked={setFile} />
        <button type="button" className="main-action" onClick={() => setMeasuring(true)}>
          {t.body.measure}
        </button>
      </header>
      {!weights && measured.length === 0 && body.photos.length === 0 && (
        <Pane className="pane-roomy">
          <Empty icon="monitor_weight" title={t.body.none} body={t.body.noneBody} />
        </Pane>
      )}
      {weights && <Bodyweight days={weights} />}
      {measured.length > 0 && (
        <Pane className="area-measured" title={t.body.measurements}>
          <ul className="measured">
            {measured.map((one) => (
              <MeasurementRow key={one.what} what={one.what} days={one.days} />
            ))}
          </ul>
        </Pane>
      )}
      {body.photos.length > 0 && <Photos photos={body.photos} imageOf={api.photo} />}
      {isMeasuring && <MeasureForm body={body} onClose={() => setMeasuring(false)} />}
      {file && <PhotoForm file={file} onClose={() => setFile(undefined)} />}
    </div>
  )
}

function Bodyweight({ days }: { days: DayValue[] }) {
  const words = useWords()
  const { t } = words
  const [range, setRange] = useState<keyof typeof RANGES>('all')
  const since = RANGES[range] === Infinity ? '' : plusDays(words.today, -RANGES[range])
  const ofRange = (all: DayValue[]) => all.filter((day) => day.day >= since)
  const averaged = ofRange(averageOf(days))
  const weighed = ofRange(days)
  const byDay = new Map(weighed.map((day) => [day.day, day.value]))
  const shown = (all: DayValue[]) => words.allShown('heaviest_weight', all, 'weight_reps')
  const [first, last] = [averaged[0], averaged.at(-1)]
  return (
    <Pane
      className="area-bodyweight"
      title={t.overview.bodyweight}
      aside={
        <Segments
          label={t.overview.bodyweight}
          value={range}
          onChange={setRange}
          options={(['quarter', 'half', 'all'] as const).map((value) => ({ value, label: t.exercises.range[value] }))}
        />
      }
    >
      <p className="hero-figure">
        <Figure of={words.weight(days.at(-1)!.value)} />
        {first && last && first !== last && (
          <small>
            {words.weightMoved(last.value - first.value)} {t.body.since(words.shortDay(first.day))}
          </small>
        )}
      </p>
      {averaged.length === 0 ? (
        <Empty icon="monitor_weight" title={t.body.none} />
      ) : (
        <LineChart
          key={range}
          label={t.overview.bodyweight}
          points={shown(averaged)}
          behind={shown(weighed)}
          height={280}
          value={(value) => words.plain([words.number(value, 1), words.units.weight])}
          axis={(value) => words.number(value, 1)}
          about={(point) => `${t.body.daily}: ${words.plain(words.weight(byDay.get(point.day)!))}`}
        />
      )}
      <ul className="legend">
        <li>
          <i className="key-line" />
          {t.body.average}
        </li>
        <li>
          <i className="key-dot" />
          {t.body.daily}
        </li>
      </ul>
    </Pane>
  )
}

function MeasurementRow({ what, days }: { what: Measurement; days: DayValue[] }) {
  const words = useWords()
  const { t } = words
  const figured = (value: number): Figured =>
    what === 'body_fat' ? [words.number(value, 1), '%'] : words.length(value)
  const [first, last] = [days[0]!, days.at(-1)!]
  return (
    <li>
      <span className="quiet">{t.measured[what]}</span>
      <Figure of={figured(last.value)} />
      <Sparkline points={days} width={200} height={44} />
      <small>
        {first === last
          ? words.shortDay(first.day)
          : `${words.signed(last.value - first.value, (value) => figured(value)[0])} ${t.body.since(words.shortDay(first.day))}`}
      </small>
    </li>
  )
}

const POSES = ['front', 'side', 'back', 'other'] as const
const poseOf = (photo: PhotoTaken): Pose | 'other' => photo.pose ?? 'other'

/** Two days beside each other, from the same side. */
function Photos({ photos, imageOf }: { photos: PhotoTaken[]; imageOf: Api['photo'] }) {
  const { t, shortDay } = useWords()
  const poses = POSES.filter((pose) => photos.some((photo) => poseOf(photo) === pose))
  const [chosenPose, setPose] = useState<Pose | 'other'>()
  const pose = chosenPose && poses.includes(chosenPose) ? chosenPose : poses[0]!
  const byDay = new Map(photos.filter((photo) => poseOf(photo) === pose).map((photo) => [photo.day, photo]))
  const days = [...byDay.keys()].sort()
  const [chosen, setChosen] = useState<{ then?: string; now?: string }>({})
  const then = chosen.then && byDay.has(chosen.then) ? chosen.then : days[0]!
  const now = chosen.now && byDay.has(chosen.now) ? chosen.now : days.at(-1)!
  const pick = (day: string) => {
    if (day === then || day === now) return
    // Whichever of the two is nearer in time moves there, and the older one stays on the left.
    const away = (other: string) => Math.abs(days.indexOf(day) - days.indexOf(other))
    const kept = away(then) <= away(now) ? now : then
    setChosen(day < kept ? { then: day, now: kept } : { then: kept, now: day })
  }
  return (
    <Pane
      className="area-photos"
      title={t.body.photos}
      aside={
        poses.length > 1 && (
          <Segments
            label={t.body.photos}
            value={pose}
            onChange={setPose}
            options={poses.map((value) => ({ value, label: t.pose[value] }))}
          />
        )
      }
    >
      <div className={`compare ${then === now ? 'is-single' : ''}`}>
        {[...new Set([then, now])].map((day) => {
          const photo = byDay.get(day)!
          return <Photo key={photo.id} photo={photo} image={imageOf(photo.id)} name={t.pose[pose]} />
        })}
      </div>
      {days.length > 2 && (
        <div className="photo-days">
          {days.toReversed().map((day) => (
            <button key={day} type="button" aria-pressed={day === then || day === now} onClick={() => pick(day)}>
              {shortDay(day)}
            </button>
          ))}
        </div>
      )}
    </Pane>
  )
}

function Photo({ photo, image, name }: { photo: PhotoTaken; image?: string; name: string }) {
  const { t, shortDay, plain, weight } = useWords()
  const hands = useHands()
  const [isEditing, setEditing] = useState(false)
  // The photo itself follows its entry a moment later.
  const [isMissing, setMissing] = useState(false)
  return (
    <figure className="photo">
      {image && !isMissing ? (
        <img src={image} alt={`${name}, ${shortDay(photo.day)}`} onError={() => setMissing(true)} />
      ) : (
        <svg viewBox="-30 -6 260 462" role="img" aria-label={image ? t.body.noPhoto : t.body.placeholder}>
          <Silhouette />
        </svg>
      )}
      <figcaption>
        <b>{shortDay(photo.day)}</b>
        {photo.weight !== undefined && <span>{plain(weight(photo.weight))}</span>}
        <Menu
          label={t.more}
          items={[
            { icon: 'edit', label: t.body.changePhoto, onPick: () => setEditing(true) },
            {
              icon: 'delete',
              label: t.body.deletePhoto,
              isDangerous: true,
              onPick: () => void hands.change('delete_photo', { photo: photo.id }, t.body.photoDeleted),
            },
          ]}
        />
      </figcaption>
      {isEditing && <PhotoForm photo={photo} onClose={() => setEditing(false)} />}
    </figure>
  )
}
