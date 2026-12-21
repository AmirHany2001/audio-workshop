import { useRef, type PointerEvent, type RefObject } from 'react'
import { draggedStart } from './mixModel'

type Options = {
  startMs: number
  durationMs: number
  timelineMs: number
  /** The lane the block moves along; its width turns pixels into time. */
  lane: RefObject<HTMLElement | null>
  onMove: (startMs: number) => void
  onGrab?: () => void
}

/** Pointer handlers that let a block be dragged sideways along a lane, in tenths of a second. */
export function useBlockDrag({ startMs, durationMs, timelineMs, lane, onMove, onGrab }: Options) {
  const held = useRef<{ x: number; start: number; width: number; timeline: number } | null>(null)
  return {
    onPointerDown(event: PointerEvent<HTMLElement>) {
      if (event.button !== 0) return
      event.stopPropagation()
      event.currentTarget.setPointerCapture?.(event.pointerId)
      held.current = {
        x: event.clientX,
        start: startMs,
        width: lane.current?.getBoundingClientRect().width ?? 0,
        timeline: timelineMs,
      }
      onGrab?.()
    },
    onPointerMove(event: PointerEvent<HTMLElement>) {
      const grip = held.current
      if (!grip) return
      onMove(draggedStart(grip.start, event.clientX - grip.x, grip.width, grip.timeline, durationMs))
    },
    onPointerUp() {
      held.current = null
    },
    onPointerCancel() {
      held.current = null
    },
  }
}
