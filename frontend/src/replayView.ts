// U3-2 — the current replay frame, shared by the battle replay with the moving parts drawn on the map (tower weapons,
// enemies, projectiles, effects) through provide/inject. Only the components that read it re-render each frame; the
// map itself (cells, routes, ranges) stays put, which keeps large maps at full frame rate.
import type { InjectionKey, Ref } from 'vue'
import type { PlacedTower } from './geometry'
import type { Frame, Shot } from './replay'
import type { fxFrame } from './replayFx'

export interface ReplayView {
  frame: Frame
  /** Animated layer of this frame; null when animations are off. */
  fx: ReturnType<typeof fxFrame> | null
  /** Shot lines still drawn as lines (animations off, or a tower type without an animation). */
  plainShots: Shot[]
  towerPos: Map<string, PlacedTower>
  /** Battle time (s). */
  t: number
}

export const REPLAY_VIEW: InjectionKey<Ref<ReplayView | null>> = Symbol('replay-view')
