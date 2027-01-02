// U3-2 — SVG tower and enemy pictures.
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import EnemySprite from '../components/EnemySprite.vue'
import TowerSprite from '../components/TowerSprite.vue'

const inSvg = (c: unknown, props: Record<string, unknown>) =>
  mount({ components: { C: c as never }, template: '<svg><C v-bind="p" /></svg>', data: () => ({ p: props }) })

describe('TowerSprite', () => {
  it('draws the weapon of each kind, the type letter and the band in the type colour', () => {
    for (const type of ['archer', 'cannon', 'magic', 'ice']) {
      const w = inSvg(TowerSprite, { type, color: '#257de0', letter: type[0].toUpperCase() })
      expect(w.find(`[data-weapon="${type}"]`).exists()).toBe(true)
      expect(w.find('text').text()).toBe(type[0].toUpperCase())
      expect(w.find('.ts-band').attributes('style')).toContain('fill')
      expect(w.find(`[data-weapon="${type}"]`).attributes('transform')).toContain('rotate(-45)')   // idle: up-right, off the cell above
    }
  })
  it('turns the weapon to the aim angle, kicks back and flashes after a shot', () => {
    const w = inSvg(TowerSprite, { type: 'cannon', color: '#f47230', letter: 'C', angle: 0, recoil: 1 })
    const g = w.find('[data-weapon="cannon"]')
    expect(g.attributes('transform')).toBe('translate(0,-11) rotate(0) translate(-2.5,0)')
    expect(w.find('.ts-muzzle').exists()).toBe(true)
    const idle = inSvg(TowerSprite, { type: 'cannon', color: '#f47230', letter: 'C', angle: 0 })
    expect(idle.find('.ts-muzzle').exists()).toBe(false)
  })
  it('an unknown tower type keeps the body and letter without a weapon picture', () => {
    const w = inSvg(TowerSprite, { type: 'laser', color: '#999', letter: 'L' })
    expect(w.find('[data-weapon="other"]').element.children).toHaveLength(0)
    expect(w.find('text').text()).toBe('L')
  })
})

describe('EnemySprite', () => {
  it('has a distinct figure per enemy type and a plain marker for unknown types', () => {
    const drawn = new Set<string>()
    for (const type of ['normal', 'fast', 'armored', 'tank']) {
      const w = inSvg(EnemySprite, { type })
      expect(w.find('[data-sprite]').attributes('data-sprite')).toBe(type)
      drawn.add(w.find('[data-sprite]').html())
    }
    expect(drawn.size).toBe(4)
    expect(inSvg(EnemySprite, { type: 'dragon' }).find('[data-sprite]').attributes('data-sprite')).toBe('other')
  })
  it('legs follow the walking phase; slowed and hit states are classes', () => {
    const a = inSvg(EnemySprite, { type: 'normal', step: 0 }).find('.es-limb line').attributes('transform')
    const b = inSvg(EnemySprite, { type: 'normal', step: Math.PI / 2 }).find('.es-limb line').attributes('transform')
    expect(a).toBe('rotate(0,-1.5,4)')
    expect(b).toBe('rotate(22,-1.5,4)')
    const s = inSvg(EnemySprite, { type: 'tank', slowed: true, hit: true }).find('[data-sprite]')
    expect(s.classes()).toEqual(expect.arrayContaining(['slowed', 'hit']))
  })
})
