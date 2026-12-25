import test from 'node:test'
import assert from 'node:assert/strict'
import {
  FILTER_KEYS, defaultAllProviderFilterSettings, normalizeAllProviderFilterSettings,
  evaluateProviderFilters, loadAllProviderFilterSettings, saveAllProviderFilterSettings
} from '../../src/assistant/offerFilterSettings.ts'

function item({ fare = 150, pickup = 3, distance = 20, duration = 40, net = 75, hourly = 90 } = {}) {
  return {
    id: 'offer-test', status: 'needs-review', createdAt: '2026-12-25T00:00:00.000Z',
    updatedAt: '2026-12-25T00:00:00.000Z', reviewedFields: [],
    draft: {
      provider: 'uber', providerConfidence: 1, source: 'notification', rawText: '',
      fields: {
        fare: { value: fare, confidence: 1, evidence: [], status: fare === null ? 'missing' : 'candidate' },
        pickupDistanceKm: { value: pickup, confidence: 1, evidence: [], status: pickup === null ? 'missing' : 'candidate' },
        distanceKm: { value: distance, confidence: 1, evidence: [], status: distance === null ? 'missing' : 'candidate' },
        durationMinutes: { value: duration, confidence: 1, evidence: [], status: duration === null ? 'missing' : 'candidate' },
        currency: { value: 'EGP', confidence: 1, evidence: [], status: 'candidate' }
      },
      nativeAnalysis: net === null && hourly === null ? undefined : {
        recommendation: 'review', netProfit: net, hourlyProfit: hourly, totalCost: 75,
        requiredFare: 120, partialCost: null, missingFields: [], reason: 'fixture',
        payloadVerified: false, userDefaults: []
      },
      warnings: [], createdAt: '2026-12-25T00:00:00.000Z'
    }
  }
}

function settings(overrides = {}) {
  const all = defaultAllProviderFilterSettings()
  for (const [key, rule] of Object.entries(overrides)) all.uber[key] = rule
  return all.uber
}

test('defines all seven independent filter dimensions', () => {
  assert.deepEqual(FILTER_KEYS, [
    'minimumFare', 'minimumNetProfit', 'minimumHourlyProfit', 'minimumReturnPerKm',
    'maximumPickupKm', 'maximumTripKm', 'maximumDurationMinutes'
  ])
})

test('evaluates each minimum and maximum at below, equal and above boundaries', () => {
  const cases = [
    ['minimumFare', 150, 149, 151],
    ['minimumNetProfit', 75, 74, 76],
    ['minimumHourlyProfit', 90, 89, 91],
    ['minimumReturnPerKm', 3.75, 3.74, 3.76],
  ]
  for (const [key, boundary, lower, higher] of cases) {
    assert.equal(evaluateProviderFilters(item(), settings({ [key]: { enabled: true, value: boundary } })).status, 'match', key + ' equality')
    const lowItem = key === 'minimumFare' ? item({ fare: lower })
      : key === 'minimumNetProfit' ? item({ net: lower })
      : key === 'minimumHourlyProfit' ? item({ hourly: lower })
      : item({ net: lower * 20 })
    const highItem = key === 'minimumFare' ? item({ fare: higher })
      : key === 'minimumNetProfit' ? item({ net: higher })
      : key === 'minimumHourlyProfit' ? item({ hourly: higher })
      : item({ net: higher * 20 })
    assert.equal(evaluateProviderFilters(lowItem, settings({ [key]: { enabled: true, value: boundary } })).status, 'below', key + ' below')
    assert.equal(evaluateProviderFilters(highItem, settings({ [key]: { enabled: true, value: boundary } })).status, 'match', key + ' above')
  }
  const maxCases = [
    ['maximumPickupKm', 3, 2.9, 3.1],
    ['maximumTripKm', 20, 19, 21],
    ['maximumDurationMinutes', 40, 39, 41],
  ]
  for (const [key, boundary, lower, higher] of maxCases) {
    assert.equal(evaluateProviderFilters(item(), settings({ [key]: { enabled: true, value: boundary } })).status, 'match', key + ' equality')
    const lowItem = key === 'maximumPickupKm' ? item({ pickup: lower })
      : key === 'maximumTripKm' ? item({ distance: lower }) : item({ duration: lower })
    const highItem = key === 'maximumPickupKm' ? item({ pickup: higher })
      : key === 'maximumTripKm' ? item({ distance: higher }) : item({ duration: higher })
    assert.equal(evaluateProviderFilters(lowItem, settings({ [key]: { enabled: true, value: boundary } })).status, 'match', key + ' below')
    assert.equal(evaluateProviderFilters(highItem, settings({ [key]: { enabled: true, value: boundary } })).status, 'below', key + ' above')
  }
})

test('disabled rules are ignored even when their metric is missing', () => {
  const decision = evaluateProviderFilters(item({ fare: null, pickup: null, distance: null, duration: null, net: null, hourly: null }), settings())
  assert.equal(decision.status, 'match')
  assert.deepEqual(decision.checked, [])
})

test('enabled rules with missing source data return incomplete instead of guessing', () => {
  const decision = evaluateProviderFilters(item({ fare: null }), settings({ minimumFare: { enabled: true, value: 100 } }))
  assert.equal(decision.status, 'incomplete')
  assert.match(decision.reasons.join(' '), /missing or invalid/)
})

test('invalid threshold values are incomplete', () => {
  for (const value of [-1, Number.NaN, Number.POSITIVE_INFINITY]) {
    const decision = evaluateProviderFilters(item(), settings({ minimumFare: { enabled: true, value } }))
    assert.equal(decision.status, 'incomplete')
  }
})

test('provider settings remain independent and normalize malformed persisted data safely', () => {
  const all = defaultAllProviderFilterSettings()
  all.uber.minimumFare = { enabled: true, value: 125 }
  all.careem.minimumFare = { enabled: true, value: 200 }
  assert.equal(all.didi.minimumFare.enabled, false)
  assert.equal(normalizeAllProviderFilterSettings(all).uber.minimumFare.value, 125)
  assert.equal(normalizeAllProviderFilterSettings(all).careem.minimumFare.value, 200)
  assert.equal(normalizeAllProviderFilterSettings({ uber: { minimumFare: { enabled: true, value: -5 } } }).uber.minimumFare.enabled, false)
})

test('settings persist and restore through local storage adapter', () => {
  let saved = null
  const storage = {
    getItem: () => saved,
    setItem: (_key, value) => { saved = value }
  }
  const all = defaultAllProviderFilterSettings()
  all.indrive.maximumTripKm = { enabled: true, value: 28 }
  assert.equal(saveAllProviderFilterSettings(all, storage), true)
  assert.equal(loadAllProviderFilterSettings(storage).indrive.maximumTripKm.value, 28)
  assert.equal(loadAllProviderFilterSettings(storage).uber.maximumTripKm.enabled, false)
})
