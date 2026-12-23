import type { ReactNode } from 'react'

/** What's under the pointer, on a small pane that stays inside the chart. */
export function Tooltip(props: { x: number; y: number; width: number; children: ReactNode }) {
  const share = props.width > 0 ? props.x / props.width : 0
  return (
    <div
      className="tooltip"
      style={{
        left: props.x,
        top: props.y,
        transform: `translate(${-Math.min(1, Math.max(0, share)) * 100}%, calc(-100% - 14px))`,
      }}
    >
      {props.children}
    </div>
  )
}
