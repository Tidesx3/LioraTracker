import { icons } from './icons'

export type IconName = keyof typeof icons

export function Icon({ name, size = 24 }: { name: IconName; size?: number }) {
  return (
    <svg className="icon" viewBox="0 0 960 960" width={size} height={size} aria-hidden="true">
      <path d={icons[name]} />
    </svg>
  )
}
