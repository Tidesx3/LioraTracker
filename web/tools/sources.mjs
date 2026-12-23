// Takes what the web app shares with the phone's from there, so it's drawn and named the same:
//   npm run sources
// - src/ui/icons.ts: the Material Symbols of core/designsystem.
// - src/data/demo/catalog.json: the best known exercises, for the made-up training. Their photos are loaded from where
//   the server gets them.
import { readFileSync, writeFileSync } from 'node:fs'

const root = new URL('../../', import.meta.url)
const read = (path) => readFileSync(new URL(path, root), 'utf8')

const ICONS = [
  'add',
  'arrow_back',
  'arrow_forward',
  'calendar_month',
  'check',
  'chevron_left',
  'chevron_right',
  'close',
  'compare',
  'delete',
  'dns',
  'download',
  'drag_indicator',
  'edit',
  'fitness_center',
  'folder',
  'history',
  'keep',
  'link',
  'menu_book',
  'monitor_weight',
  'monitoring',
  'more_vert',
  'photo_library',
  'remove',
  'replay',
  'search',
  'swap_horiz',
  'timer',
  'today',
  'trending_down',
  'trending_up',
  'trophy',
  'view_agenda',
  'visibility_off',
  'warning',
]

const icons = ICONS.map((name) => {
  const xml = read(`core/designsystem/src/commonMain/composeResources/drawable/ic_${name}.xml`)
  const paths = [...xml.matchAll(/android:pathData="([^"]+)"/g)].map((match) => match[1])
  return `  ${name}: '${paths.join(' ')}',`
})
writeFileSync(
  new URL('web/src/ui/icons.ts', root),
  `// Written by tools/sources.mjs. Material Symbols Rounded, 960 by 960.\nexport const icons = {\n${icons.join('\n')}\n}\n`,
)

const KNOWN = 160
const { exercises } = JSON.parse(read('app/android/src/main/assets/seed/exercises.json'))
const repository = read('core/data/src/commonMain/kotlin/app/liora/core/data/exercise/ExerciseRepository.kt')
const pictures = /CATALOG_PICTURES =\s*"([^"]+)"/.exec(repository)[1]
const known = exercises
  .filter((exercise) => exercise.rank)
  .sort((a, b) => a.rank - b.rank)
  .slice(0, KNOWN)
  .map(({ names, tracking, equipment, primary, secondary, images, instructions }) => ({
    names,
    tracking,
    equipment,
    primary,
    secondary,
    pictures: images.map((path) => pictures + path),
    howTo: instructions,
  }))
writeFileSync(new URL('web/src/data/demo/catalog.json', root), JSON.stringify(known, null, 1) + '\n')
console.log(`${icons.length} icons, ${known.length} exercises`)
