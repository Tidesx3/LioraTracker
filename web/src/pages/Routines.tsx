import { useMemo, useState } from 'react'
import { type EntryEdit, toDraft, toEdit } from '../data/editing'
import type { Api, FolderInList, RoutineDraft, RoutineInList, RoutinePage, Routines as Answer } from '../data/types'
import { editLink, goTo, link, moveOn, newLink, type Route } from '../router'
import { useWords } from '../texts'
import { BodyFigure } from '../ui/BodyFigure'
import { Dialog } from '../ui/Dialog'
import { DraftForm } from '../ui/DraftForm'
import { EntriesEditor } from '../ui/EntriesEditor'
import { Field, Notes } from '../ui/fields'
import { useHands } from '../ui/Hands'
import { Icon } from '../ui/Icon'
import { Menu } from '../ui/Menu'
import { MuscleBars } from '../ui/MuscleBars'
import { Chip, Empty, ExerciseTile, LetterTile, Pane, useAnswer } from '../ui/parts'
import { useOrder, useSorting } from '../ui/sorting'
import { PlannedSets } from './Overview'

export function Routines({ api, route }: { api: Api; route: Route }) {
  const { t } = useWords()
  const all = useAnswer(api, (api) => api.routines())?.answer
  // Beside the list, the routine whose turn it is stands open.
  const openId = route.isNew ? undefined : (route.id ?? firstOf(all))
  const asked = useAnswer(api, async (api) => (openId ? api.routine(openId) : undefined), openId)
  const [isNaming, setNaming] = useState(false)
  if (!all) return null
  const hasDetail = route.id !== undefined || route.isNew
  const routine = asked?.answer
  const folderDialog = isNaming && <FolderDialog onClose={() => setNaming(false)} />
  if (all.routines.length + all.folders.length === 0 && !route.isNew) {
    return (
      <div>
        <header className="page-head">
          <h1>{t.routines.title}</h1>
        </header>
        <Pane className="pane-roomy">
          <Empty icon="fitness_center" title={t.routines.none} body={t.routines.noneBody}>
            <a className="main-action" href={newLink('routines')}>
              {t.routines.new}
            </a>
          </Empty>
        </Pane>
      </div>
    )
  }
  return (
    <div className={`two-panes ${hasDetail ? 'has-detail' : ''}`}>
      <div className="list-pane">
        <header className="page-head with-actions">
          <h1>{t.routines.title}</h1>
          <button type="button" className="round" title={t.routines.newFolder} onClick={() => setNaming(true)}>
            <Icon name="folder" />
            <span className="sr-only">{t.routines.newFolder}</span>
          </button>
          <a className="round is-main" href={newLink('routines')} title={t.routines.new} aria-label={t.routines.new}>
            <Icon name="add" />
          </a>
        </header>
        <Folders all={all} openId={openId} />
      </div>
      <div className="detail-pane">
        {route.isNew ? (
          <RoutineForm key={`new ${route.from}`} api={api} all={all} draft={emptyRoutine(route.from)} />
        ) : route.isEditing ? (
          <EditRoutine key={openId} api={api} all={all} id={openId!} />
        ) : routine ? (
          <RoutineDetail routine={routine} all={all} />
        ) : openId ? (
          asked && <Gone />
        ) : (
          <Empty icon="fitness_center" title={t.routines.pick} body={t.routines.pickBody} />
        )}
      </div>
      {folderDialog}
    </div>
  )
}

function Gone() {
  const { t } = useWords()
  return (
    <Empty icon="fitness_center" title={t.routines.gone}>
      <a className="tonal" href={link('routines')}>
        {t.all}
      </a>
    </Empty>
  )
}

const emptyRoutine = (folder?: string): RoutineDraft => ({ name: '', folder, exercises: [] })

function firstOf(all: Answer | undefined): string | undefined {
  const next = all?.folders.find((folder) => folder.next)?.next
  return next ?? all?.routines[0]?.id
}

function Folders({ all, openId }: { all: Answer; openId?: string }) {
  const { t } = useWords()
  const hands = useHands()
  const loose = all.routines.filter((routine) => !all.folders.some((folder) => folder.id === routine.folder))
  const [folders, move] = useOrder(all.folders, (folders) => hands.change('arrange_routines', { folders }))
  const sorting = useSorting<HTMLDivElement>(folders.length, (from, to) => void move(from, to))
  return (
    <>
      <div ref={sorting.list} className={`folders ${sorting.isSorting ? 'is-sorting' : ''}`}>
        {folders.map((folder, nth) => (
          <div key={folder.id} className={sorting.nameOf(nth)} style={sorting.styleOf(nth)}>
            <Folder
              folder={folder}
              routines={all.routines.filter((routine) => routine.folder === folder.id)}
              handle={folders.length > 1 && sorting.handle(nth, folder.name)}
              openId={openId}
            />
          </div>
        ))}
      </div>
      {(loose.length > 0 || all.folders.length === 0) && (
        <Pane title={all.folders.length > 0 ? t.routines.loose : undefined} label={t.routines.loose}>
          <RoutineRows routines={loose} openId={openId} />
        </Pane>
      )}
    </>
  )
}

function Folder(props: { folder: FolderInList; routines: RoutineInList[]; handle: React.ReactNode; openId?: string }) {
  const { t } = useWords()
  const hands = useHands()
  const { folder, routines } = props
  const [isNaming, setNaming] = useState(false)
  const { id, name, rotation } = folder
  return (
    <section className="pane folder" aria-label={name}>
      <header className="pane-head">
        {props.handle}
        <h2>{name}</h2>
        {rotation && <Chip tone="accent">{t.routines.rotation}</Chip>}
        <Menu
          label={t.more}
          items={[
            { icon: 'add', label: t.routines.new, onPick: () => goTo(newLink('routines', id)) },
            { icon: 'edit', label: t.rename, onPick: () => setNaming(true) },
            {
              icon: 'replay',
              label: rotation ? t.routines.endRotation : t.routines.startRotation,
              onPick: () =>
                void hands.change(
                  'save_folder',
                  { folder: id, rotation: !rotation },
                  rotation ? t.routines.rotationEnded : t.routines.rotationStarted,
                ),
            },
            {
              icon: 'delete',
              label: t.routines.deleteFolder,
              isDangerous: true,
              onPick: () => void hands.change('delete_folder', { folder: id }, t.routines.folderDeleted(name)),
            },
          ]}
        />
      </header>
      {routines.length === 0 ? (
        <p className="quiet">{t.routines.emptyFolder}</p>
      ) : (
        <RoutineRows routines={routines} openId={props.openId} next={folder.next} />
      )}
      {isNaming && <FolderDialog folder={folder} onClose={() => setNaming(false)} />}
    </section>
  )
}

function RoutineRows(props: { routines: RoutineInList[]; openId?: string; next?: string }) {
  const { t, sets, recentDayInside } = useWords()
  const hands = useHands()
  const { openId, next } = props
  const [routines, move] = useOrder(props.routines, (routines) => hands.change('arrange_routines', { routines }))
  const sorting = useSorting<HTMLUListElement>(routines.length, (from, to) => void move(from, to))
  return (
    <ul ref={sorting.list} className={`rows ${sorting.isSorting ? 'is-sorting' : ''}`}>
      {routines.map((routine, nth) => (
        <li key={routine.id} className={`sortable ${sorting.nameOf(nth)}`} style={sorting.styleOf(nth)}>
          <a
            className={`row ${routine.id === openId ? 'is-selected' : ''}`}
            href={link('routines', routine.id)}
            aria-current={routine.id === openId || undefined}
          >
            <LetterTile name={routine.name} />
            <span className="row-text">
              <b>{routine.name}</b>
              <small>
                {[
                  t.routines.exercises(routine.exercises.length),
                  routine.lastDone ? recentDayInside(routine.lastDone) : sets(routine.sets),
                ].join(' · ')}
              </small>
            </span>
            {routine.id === next && <Chip tone="accent">{t.routines.next}</Chip>}
          </a>
          {routines.length > 1 && sorting.handle(nth, routine.name)}
        </li>
      ))}
    </ul>
  )
}

/** Names a folder, or makes one. */
function FolderDialog({ folder, onClose }: { folder?: FolderInList; onClose: () => void }) {
  const { t } = useWords()
  const hands = useHands()
  const [name, setName] = useState(folder?.name ?? '')
  const save = async () => {
    const done = await hands.change(
      'save_folder',
      { folder: folder?.id, name },
      folder ? t.saved : t.routines.folderMade(name.trim()),
    )
    if (done) onClose()
  }
  return (
    <Dialog
      title={folder ? t.rename : t.routines.newFolder}
      onClose={onClose}
      onDone={() => void save()}
      actions={
        <>
          <button type="button" className="plain" onClick={onClose}>
            {t.cancel}
          </button>
          <button type="submit" className="main-action">
            {folder ? t.save : t.create}
          </button>
        </>
      }
    >
      <Field label={t.routines.folderName} hint={folder ? undefined : t.routines.folderHint}>
        <input
          className="input"
          required
          data-first
          maxLength={120}
          value={name}
          onChange={(event) => setName(event.target.value)}
        />
      </Field>
    </Dialog>
  )
}

function RoutineDetail({ routine: page, all }: { routine: RoutinePage; all: Answer }) {
  const words = useWords()
  const { t } = words
  const hands = useHands()
  const { routine } = page
  const id = routine.id!
  const [isMoving, setMoving] = useState(false)
  const working = page.planned.reduce((sum, exercise) => sum + exercise.sets, 0)
  const copy = async () => {
    const name = t.routines.copyOf(routine.name)
    const done = await hands.change('copy_routine', { routine: id, name }, t.routines.copied(name))
    if (done?.routineId) goTo(link('routines', done.routineId))
  }
  const remove = async () => {
    const done = await hands.change('delete_routine', { routines: [id] }, t.deleted(routine.name))
    if (done) moveOn(link('routines'))
  }
  return (
    <article className="detail">
      <header className="page-head with-actions">
        <a className="round only-narrow" href={link('routines')} aria-label={t.back}>
          <Icon name="arrow_back" />
        </a>
        <h1>{routine.name}</h1>
        <a className="tonal" href={editLink('routines', id)}>
          <Icon name="edit" size={18} />
          {t.edit.edit}
        </a>
        <Menu
          label={t.more}
          items={[
            {
              icon: 'history',
              label: t.routines.log,
              onPick: () => goTo(newLink('history', id)),
            },
            { icon: 'compare', label: t.routines.copy, onPick: () => void copy() },
            all.folders.length > 0 && { icon: 'folder', label: t.routines.moveTo, onPick: () => setMoving(true) },
            { icon: 'delete', label: t.routines.delete, isDangerous: true, onPick: () => void remove() },
          ]}
        />
        <p>
          {[
            page.folder,
            words.sets(working),
            page.lastDone ? t.routines.times(page.times, words.recentDayInside(page.lastDone)) : t.routines.never,
          ]
            .filter(Boolean)
            .join(' · ')}
        </p>
      </header>
      {routine.notes && (
        <Pane className="pane-note">
          <p>{routine.notes}</p>
        </Pane>
      )}
      <Pane title={t.exercises.title} aside={<small>{t.routines.asNext}</small>}>
        {page.planned.length === 0 ? (
          <Empty icon="fitness_center" title={t.routines.noExercises}>
            <a className="tonal" href={editLink('routines', id)}>
              {t.edit.addExercises}
            </a>
          </Empty>
        ) : (
          <ul className="plan plan-long">
            {page.planned.map((exercise, nth) => {
              const entry = routine.exercises[nth]
              return (
                <li key={nth} className={entry?.superset ? 'is-superset' : ''}>
                  <ExerciseTile name={exercise.name} picture={exercise.picture} />
                  <div className="row-text">
                    <a href={link('exercises', exercise.id)}>
                      {exercise.name}
                      {entry?.progression && (
                        <span className="progresses" title={t.edit.double}>
                          <Icon name="trending_up" size={16} />
                          <span className="sr-only">{t.edit.double}</span>
                        </span>
                      )}
                    </a>
                    {entry?.note && <small>{entry.note}</small>}
                    <span className="chips">
                      {entry?.superset && <Chip tone="accent">{t.history.superset(entry.superset)}</Chip>}
                      {entry?.rest !== undefined && (
                        <Chip icon="timer">{entry.rest > 0 ? words.clock(entry.rest) : t.edit.noRest}</Chip>
                      )}
                    </span>
                  </div>
                  <PlannedSets exercise={exercise} />
                </li>
              )
            })}
          </ul>
        )}
      </Pane>
      {Object.keys(page.muscles).length > 0 && (
        <Pane title={t.routines.works}>
          <div className="muscles">
            <BodyFigure sets={page.muscles} />
            <MuscleBars sets={page.muscles} limit={8} />
          </div>
        </Pane>
      )}
      {isMoving && <MoveDialog routine={page} all={all} onClose={() => setMoving(false)} />}
    </article>
  )
}

function MoveDialog({ routine, all, onClose }: { routine: RoutinePage; all: Answer; onClose: () => void }) {
  const { t } = useWords()
  const hands = useHands()
  const { id, name, folder } = routine.routine
  const move = async (to: FolderInList | undefined) => {
    onClose()
    if (to?.id === folder) return
    const said = to ? t.routines.movedTo(name, to.name) : t.routines.movedOut(name)
    await hands.change('edit_routine', { routines: [id], folder: to?.id ?? null }, said)
  }
  return (
    <Dialog title={t.routines.moveTo} onClose={onClose}>
      <ul className="rows">
        {[...all.folders, undefined].map((one) => (
          <li key={one?.id ?? ''}>
            <button
              type="button"
              className={`row ${one?.id === folder ? 'is-selected' : ''}`}
              onClick={() => void move(one)}
            >
              <span className="tile">
                <Icon name={one ? 'folder' : 'remove'} size={20} />
              </span>
              <span className="row-text">
                <b>{one?.name ?? t.routines.noFolder}</b>
              </span>
              {one?.id === folder && <Icon name="check" size={20} />}
            </button>
          </li>
        ))}
      </ul>
    </Dialog>
  )
}

function EditRoutine({ api, all, id }: { api: Api; all: Answer; id: string }) {
  const asked = useAnswer(api, (api) => api.routine(id))
  // The first answer stays: what's typed isn't lost when the routine is deleted elsewhere meanwhile.
  const [draft, setDraft] = useState<RoutineDraft>()
  if (!draft && asked?.answer) setDraft(asked.answer.routine)
  if (draft) return <RoutineForm api={api} all={all} draft={draft} />
  return asked && <Gone />
}

function RoutineForm({ api, all, draft }: { api: Api; all: Answer; draft: RoutineDraft }) {
  const { t } = useWords()
  const hands = useHands()
  const [first] = useState(() => ({ ...draft, exercises: toEdit(draft.exercises) }))
  const [routine, setRoutine] = useState(first)
  const isNew = draft.id === undefined
  const toSend = useMemo(() => ({ ...routine, exercises: toDraft(routine.exercises) }), [routine])
  return (
    <DraftForm
      title={isNew ? t.routines.new : t.routines.edit}
      isChanged={routine !== first}
      onSave={(force) =>
        hands.attempt(
          'save_routine',
          { routine: toSend, force },
          isNew ? t.routines.made(routine.name.trim()) : t.saved,
        )
      }
      onSaved={(id) => moveOn(link('routines', id))}
      onCancel={() => goTo(link('routines', draft.id))}
    >
      <Pane>
        <div className="form">
          <Field label={t.name}>
            <input
              className="input"
              required
              autoFocus={isNew}
              maxLength={120}
              placeholder={t.routines.namePlaceholder}
              value={routine.name}
              onChange={(event) => setRoutine({ ...routine, name: event.target.value })}
            />
          </Field>
          {all.folders.length > 0 && (
            <Field label={t.routines.folder}>
              <select
                value={routine.folder ?? ''}
                onChange={(event) => setRoutine({ ...routine, folder: event.target.value || undefined })}
              >
                <option value="">{t.routines.noFolder}</option>
                {all.folders.map((folder) => (
                  <option key={folder.id} value={folder.id}>
                    {folder.name}
                  </option>
                ))}
              </select>
            </Field>
          )}
          <Field label={t.note} className="is-whole">
            <Notes
              value={routine.notes ?? ''}
              placeholder={t.routines.notePlaceholder}
              onChange={(event) => setRoutine({ ...routine, notes: event.target.value || undefined })}
            />
          </Field>
        </div>
      </Pane>
      <EntriesEditor
        api={api}
        kind="routine"
        entries={routine.exercises}
        onChange={(change: (entries: EntryEdit[]) => EntryEdit[]) =>
          setRoutine((now) => ({ ...now, exercises: change(now.exercises) }))
        }
      />
    </DraftForm>
  )
}
