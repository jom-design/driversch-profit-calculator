import test from 'node:test'
import assert from 'node:assert/strict'
import { mergeStoredSettings } from '../../src/lib/settingsMerge.ts'
import { DEFAULT_SETTINGS } from '../../src/types.ts'

test('Careem commission is preserved when loading saved settings', () => {
  const merged = mergeStoredSettings({
    ...DEFAULT_SETTINGS,
    commission: { ...DEFAULT_SETTINGS.commission, Careem: 12.5 }
  })
  assert.equal(merged.commission.Careem, 12.5)
})

test('legacy settings without Careem commission receive only the safe placeholder', () => {
  const legacy = { ...DEFAULT_SETTINGS, commission: { Uber: 10, DiDi: 8, inDrive: 0, 'أخرى': 0 } }
  const merged = mergeStoredSettings(legacy)
  assert.equal(merged.commission.Careem, 0)
  assert.equal(merged.commission.Uber, 10)
})
