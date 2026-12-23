import { type ChangeEvent, useEffect, useMemo, useRef, useState } from 'react'
import { type Measurement, type Body, type Photo, type Pose } from '../data/types'
import { useWords } from '../texts'
import { Dialog } from '../ui/Dialog'
import { Field, FigureInput } from '../ui/fields'
import { useHands } from '../ui/Hands'
import { Segments } from '../ui/parts'

const GROUPS: Measurement[][] = [
  ['bodyweight', 'body_fat'],
  ['neck', 'shoulders', 'chest', 'abdomen', 'waist', 'hips'],
  ['biceps_left', 'biceps_right', 'forearm_left', 'forearm_right'],
  ['thigh_left', 'thigh_right', 'calf_left', 'calf_right'],
]

type Values = Partial<Record<Measurement, number>>

/** Writes down what was measured on a day, or corrects it. */
export function MeasureForm({ body, onClose }: { body: Body; onClose: () => void }) {
  const words = useWords()
  const { t, today } = words
  const hands = useHands()
  const [day, setDay] = useState(today)
  /** What was typed for the day, which is what's sent. */
  const [typed, setTyped] = useState<Map<Measurement, number | undefined>>(new Map())
  const [before, last] = useMemo(() => {
    const before: Values = {}
    const last: Values = {}
    for (const { what, days } of body.measurements) {
      before[what] = days.find((one) => one.day === day)?.value
      last[what] = days.findLast((one) => one.day <= day)?.value
    }
    return [before, last]
  }, [body, day])

  const typings = { bodyweight: words.typeWeight(), body_fat: words.typePercent(), length: words.typeLength() }
  const typingOf = (what: Measurement) =>
    what === 'bodyweight' || what === 'body_fat' ? typings[what] : typings.length
  const unitOf = (what: Measurement) =>
    what === 'bodyweight' ? words.units.weight : what === 'body_fat' ? '%' : words.units.length
  const sent = (what: Measurement, value: number | undefined) => {
    if (value === undefined) return null
    if (what === 'body_fat') return value
    return what === 'bodyweight' ? words.sentWeight(value) : words.sentLength(value)
  }
  const save = async () => {
    const values = Object.fromEntries([...typed].map(([what, value]) => [what, sent(what, value)]))
    if (typed.size === 0) return onClose()
    if (await hands.change('save_body_measurements', { days: [{ day, values }] }, t.body.saved)) onClose()
  }
  return (
    <Dialog
      title={t.body.measure}
      onClose={onClose}
      onDone={() => void save()}
      isWide
      actions={
        <>
          <button type="button" className="plain" onClick={onClose}>
            {t.cancel}
          </button>
          <button type="submit" className="main-action">
            {t.save}
          </button>
        </>
      }
    >
      <div className="form measures">
        <Field label={t.day} className="is-whole">
          <input
            className="input"
            type="date"
            required
            max={today}
            value={day}
            onChange={(event) => {
              setDay(event.target.value)
              setTyped(new Map())
            }}
          />
        </Field>
        {GROUPS.map((group, nth) => (
          <div key={nth} className="measure-group">
            {group.map((what) => (
              <Field key={`${what} ${day}`} label={`${t.measured[what]} (${unitOf(what)})`}>
                <FigureInput
                  {...typingOf(what)}
                  data-first={what === 'bodyweight' || undefined}
                  value={typed.has(what) ? typed.get(what) : before[what]}
                  // What it was last says what's likely, and catches a slip.
                  placeholder={last[what] === undefined ? '–' : typingOf(what).write(last[what])}
                  onChange={(value) => setTyped((now) => new Map(now).set(what, value))}
                />
              </Field>
            ))}
          </div>
        ))}
      </div>
    </Dialog>
  )
}

const POSES: Pose[] = ['front', 'side', 'back']
/** Sharp enough for a whole screen, and small enough to send. */
const LONGEST_SIDE = 2_048

/** A photo to add, or the [photo] to say something else about. */
export function PhotoForm({ photo, file, onClose }: { photo?: Photo; file?: File; onClose: () => void }) {
  const { t, today } = useWords()
  const hands = useHands()
  const canvas = useRef<HTMLCanvasElement>(null)
  const [state, setState] = useState<'reading' | 'ready' | 'broken'>(file ? 'reading' : 'ready')
  const [pose, setPose] = useState<Pose | 'other'>(photo?.pose ?? (photo ? 'other' : 'front'))
  const [day, setDay] = useState(() => {
    if (photo) return photo.day
    // Pictures from the camera say when they were taken; the browser passes on when they were last touched.
    const taken = file && new Date(file.lastModified)
    const asDay =
      taken &&
      [taken.getFullYear(), taken.getMonth() + 1, taken.getDate()]
        .map((part) => String(part).padStart(2, '0'))
        .join('-')
    return asDay && asDay <= today ? asDay : today
  })
  const [isBusy, setBusy] = useState(false)

  // The page's rules allow pictures only from the server, but it may draw one itself.
  useEffect(() => {
    if (!file) return
    let isOver = false
    createImageBitmap(file).then(
      (image) => {
        const it = canvas.current
        if (isOver || !it) return image.close()
        const scale = Math.min(1, LONGEST_SIDE / Math.max(image.width, image.height))
        it.width = Math.round(image.width * scale)
        it.height = Math.round(image.height * scale)
        it.getContext('2d')!.drawImage(image, 0, 0, it.width, it.height)
        image.close()
        setState('ready')
      },
      () => {
        if (!isOver) setState('broken')
      },
    )
    return () => {
      isOver = true
    }
  }, [file])

  const save = async () => {
    setBusy(true)
    const about = { day, pose: pose === 'other' ? null : pose }
    const done = photo
      ? await hands.change('save_photo', { photo: photo.id, ...about }, t.saved)
      : await hands.change('save_photo', { image: imageIn(canvas.current!), ...about }, t.body.photoAdded)
    setBusy(false)
    if (done) onClose()
  }
  return (
    <Dialog
      title={photo ? t.body.changePhoto : t.body.addPhoto}
      onClose={onClose}
      onDone={() => void save()}
      actions={
        <>
          <button type="button" className="plain" onClick={onClose}>
            {t.cancel}
          </button>
          <button type="submit" className="main-action" disabled={isBusy || state !== 'ready'}>
            {photo ? t.save : t.add}
          </button>
        </>
      }
    >
      <div className="form">
        {file &&
          (state === 'broken' ? (
            <p className="is-whole hint is-missing">{t.declined.not_a_photo}</p>
          ) : (
            <canvas ref={canvas} className="is-whole photo-preview" aria-label={t.body.preview} />
          ))}
        <Field label={t.day} className="is-whole">
          <input
            className="input"
            type="date"
            required
            max={today}
            value={day}
            onChange={(event) => setDay(event.target.value)}
          />
        </Field>
        <Segments
          className="is-whole"
          label={t.body.from}
          value={pose}
          onChange={setPose}
          options={[...POSES, 'other' as const].map((value) => ({ value, label: t.pose[value] }))}
        />
      </div>
    </Dialog>
  )
}

/** The picture as the server takes it: a JPEG in base64. */
const imageIn = (canvas: HTMLCanvasElement) => canvas.toDataURL('image/jpeg', 0.88).replace(/^data:[^,]*,/, '')

/** Lets a photo be chosen, or taken on a phone. */
export function PhotoPicker({ label, onPicked }: { label: string; onPicked: (file: File) => void }) {
  return (
    <label className="tonal file-button">
      {label}
      <input
        type="file"
        accept="image/*"
        className="sr-only"
        onChange={(event: ChangeEvent<HTMLInputElement>) => {
          const file = event.target.files?.[0]
          // The same one can be picked again.
          event.target.value = ''
          if (file) onPicked(file)
        }}
      />
    </label>
  )
}
