import test from 'node:test'
import assert from 'node:assert/strict'
import { summarizeOffers } from '../../src/assistant/offerStats.ts'
import { defaultAllProviderFilterSettings } from '../../src/assistant/offerFilterSettings.ts'

const range = { fromIso: '2026-12-20T00:00:00.000Z', toIso: '2026-12-27T00:00:00.000Z' }

function item({ id = 'o', provider = 'uber', status = 'needs-review', createdAt = '2026-12-25T10:00:00.000Z', analysed = true, net = 80, pickup = 3 } = {}) {
  const value = (v) => ({ value: v, confidence: 1, evidence: [], status: v === null ? 'missing' : 'candidate' })
  return {
    id, status, createdAt, updatedAt: createdAt, reviewedFields: [],
    draft: {
      provider, providerConfidence: 1, source: 'notification', rawText: '',
      fields: { fare: value(150), distanceKm: value(20), durationMinutes: value(40), pickupDistanceKm: value(pickup), currency: value('EGP') },
      nativeAnalysis: analysed ? {
        recommendation: 'review', netProfit: net, hourlyProfit: 90, totalCost: 70, requiredFare: 120,
        partialCost: null, missingFields: [], reason: 'test', payloadVerified: false, userDefaults: [],
      } : undefined,
      warnings: [], createdAt: createdAt,
    },
  }
}

function withRule(settings, provider, key, value) {
  const next = structuredClone(settings)
  next[provider][key] = { enabled: true, value }
  return next
}

test('counts captured, analyzed and driver-confirmed offers per provider', () => {
  const items = [
    item({ id: 'a', provider: 'uber', status: 'confirmed' }),
    item({ id: 'b', provider: 'careem', status: 'rejected' }),
    item({ id: 'c', provider: 'didi', analysed: false }),
  ]
  const s = summarizeOffers(items, defaultAllProviderFilterSettings(), range)
  assert.equal(s.total, 3)
  assert.equal(s.byProvider.uber.captured, 1)
  assert.equal(s.byProvider.uber.confirmed, 1)
  assert.equal(s.byProvider.careem.rejected, 1)
  assert.equal(s.byProvider.didi.analyzed, 0)
  assert.equal(s.byProvider.didi.captured, 1)
})

test('completed trips are never reported as tracked', () => {
  const s = summarizeOffers([item()], defaultAllProviderFilterSettings(), range)
  assert.equal(s.completedTripsTracked, false)
})

test('a provider only counts its own filter rules', () => {
  const base = defaultAllProviderFilterSettings()
  const settings = withRule(base, 'uber', 'maximumPickupKm', 2)
  const items = [item({ id: 'u', provider: 'uber', pickup: 3 }), item({ id: 'c', provider: 'careem', pickup: 3 })]
  const s = summarizeOffers(items, settings, range)
  assert.equal(s.byProvider.uber.below, 1)
  assert.equal(s.byProvider.careem.unfiltered, 1)
  assert.equal(s.byProvider.careem.below, 0)
})

test('missing source data is incomplete, never a match', () => {
  const base = defaultAllProviderFilterSettings()
  const settings = withRule(base, 'uber', 'minimumNetProfit', 50)
  const s = summarizeOffers([item({ net: null })], settings, range)
  assert.equal(s.byProvider.uber.incomplete, 1)
  assert.equal(s.byProvider.uber.matched, 0)
})

test('an offer that meets an enabled rule is counted as matched', () => {
  const settings = withRule(defaultAllProviderFilterSettings(), 'uber', 'minimumNetProfit', 50)
  const s = summarizeOffers([item({ net: 80 })], settings, range)
  assert.equal(s.byProvider.uber.matched, 1)
})

test('offers outside the range are excluded and invalid dates are reported', () => {
  const items = [
    item({ id: 'in', createdAt: '2026-12-25T10:00:00.000Z' }),
    item({ id: 'before', createdAt: '2026-12-19T23:59:59.000Z' }),
    item({ id: 'end', createdAt: '2026-12-27T00:00:00.000Z' }),
    item({ id: 'bad', createdAt: 'not-a-date' }),
  ]
  const s = summarizeOffers(items, defaultAllProviderFilterSettings(), range)
  assert.equal(s.total, 1)
  assert.equal(s.skippedInvalidDate, 1)
})

test('an unknown source is kept apart and never filtered by a provider rule', () => {
  const settings = withRule(defaultAllProviderFilterSettings(), 'uber', 'minimumFare', 500)
  const s = summarizeOffers([item({ provider: 'unknown' })], settings, range)
  assert.equal(s.byProvider.unknown.captured, 1)
  assert.equal(s.byProvider.unknown.unfiltered, 1)
  assert.equal(s.byProvider.uber.captured, 0)
})
