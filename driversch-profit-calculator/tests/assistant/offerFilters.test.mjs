import test from 'node:test'
import assert from 'node:assert/strict'
import { classifyOfferAgainstFilters } from '../../src/assistant/offerFilters.ts'

function item({ fare = 150, pickup = 3, net = 75 } = {}) {
  return {
    id: 'offer-1', status: 'needs-review', createdAt: '2026-12-25T00:00:00.000Z',
    updatedAt: '2026-12-25T00:00:00.000Z', reviewedFields: [],
    draft: {
      provider: 'indrive', providerConfidence: 1, source: 'notification', rawText: '',
      fields: {
        fare: { value: fare, confidence: 1, evidence: [], status: fare === null ? 'missing' : 'candidate' },
        pickupDistanceKm: { value: pickup, confidence: 1, evidence: [], status: pickup === null ? 'missing' : 'candidate' },
        distanceKm: { value: 20, confidence: 1, evidence: [], status: 'candidate' },
        durationMinutes: { value: 40, confidence: 1, evidence: [], status: 'candidate' },
        currency: { value: 'EGP', confidence: 1, evidence: [], status: 'candidate' }
      },
      nativeAnalysis: net === undefined ? undefined : {
        recommendation: 'accept', netProfit: net, hourlyProfit: 90, totalCost: 75,
        requiredFare: 120, partialCost: null, missingFields: [], reason: 'test',
        payloadVerified: true, userDefaults: []
      },
      warnings: [], createdAt: '2026-12-25T00:00:00.000Z'
    }
  }
}

test('matches when every configured threshold is satisfied', () => {
  assert.equal(classifyOfferAgainstFilters(item(), {
    minimumFare: 120, maximumPickupKm: 5, minimumNetProfit: 60
  }), 'match')
})

test('marks an offer outside filters when any known value misses a threshold', () => {
  assert.equal(classifyOfferAgainstFilters(item(), {
    minimumFare: 160, maximumPickupKm: 5, minimumNetProfit: 60
  }), 'below')
  assert.equal(classifyOfferAgainstFilters(item(), {
    minimumFare: 120, maximumPickupKm: 2, minimumNetProfit: 60
  }), 'below')
  assert.equal(classifyOfferAgainstFilters(item(), {
    minimumFare: 120, maximumPickupKm: 5, minimumNetProfit: 80
  }), 'below')
})

test('never guesses missing fare, pickup distance, or net profit', () => {
  assert.equal(classifyOfferAgainstFilters(item({ fare: null }), {
    minimumFare: 100, maximumPickupKm: null, minimumNetProfit: null
  }), 'incomplete')
  assert.equal(classifyOfferAgainstFilters(item({ pickup: null }), {
    minimumFare: null, maximumPickupKm: 5, minimumNetProfit: null
  }), 'incomplete')
  assert.equal(classifyOfferAgainstFilters(item({ net: undefined }), {
    minimumFare: null, maximumPickupKm: null, minimumNetProfit: 50
  }), 'incomplete')
})

test('empty criteria match without inventing or changing the native recommendation', () => {
  assert.equal(classifyOfferAgainstFilters(item({ net: undefined }), {
    minimumFare: null, maximumPickupKm: null, minimumNetProfit: null
  }), 'match')
})

test('rejects invalid negative or non-finite thresholds as incomplete', () => {
  assert.equal(classifyOfferAgainstFilters(item(), {
    minimumFare: -1, maximumPickupKm: null, minimumNetProfit: null
  }), 'incomplete')
  assert.equal(classifyOfferAgainstFilters(item(), {
    minimumFare: Number.NaN, maximumPickupKm: null, minimumNetProfit: null
  }), 'incomplete')
})
