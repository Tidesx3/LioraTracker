import { useLayoutEffect, useRef, useState } from 'react'

/** The size an element has right now, for charts that draw in real pixels. */
export function useSize<Kind extends Element>() {
  const ref = useRef<Kind>(null)
  const [size, setSize] = useState({ width: 0, height: 0 })
  useLayoutEffect(() => {
    const element = ref.current
    if (!element) return
    const measure = () => setSize({ width: element.clientWidth, height: element.clientHeight })
    measure()
    const observer = new ResizeObserver(measure)
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  return [ref, size] as const
}
