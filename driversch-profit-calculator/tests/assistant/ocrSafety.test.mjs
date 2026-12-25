import test from 'node:test'
import assert from 'node:assert/strict'
import { detectOcrApp, extractOcrDistances, extractOcrTripDuration } from '../../src/lib/ocr.ts'
import { parseDistance, parseDuration } from '../../src/lib/numberParser.ts'

test('OCR provider detection recognizes Careem Captain without guessing unknown brands', () => {
  assert.equal(detectOcrApp('Careem Captain'), 'Careem')
  assert.equal(detectOcrApp('كريم - عرض رحلة'), 'Careem')
  assert.equal(detectOcrApp('Unknown driver app'), 'أخرى')
})

test('OCR extracts pickup and passenger distances only from explicit labels', () => {
  assert.deepEqual(
    extractOcrDistances('مسافة الوصول: ٣ كم\nمسافة الرحلة: ٢٢ كم'),
    { pickupKm: 3, passengerKm: 22 }
  )
})

test('OCR does not guess the meaning of two unlabelled distances', () => {
  assert.deepEqual(
    extractOcrDistances('3 كم\n22 كم'),
    { pickupKm: null, passengerKm: null }
  )
})

test('OCR keeps a single labelled distance in its own field only', () => {
  assert.deepEqual(
    extractOcrDistances('Pickup distance: 1.5 km'),
    { pickupKm: 1.5, passengerKm: null }
  )
})

test('OCR converts explicitly labelled metres to kilometres', () => {
  assert.deepEqual(
    extractOcrDistances('To pickup: 750 متر; Trip distance: ١٨ كم'),
    { pickupKm: 0.75, passengerKm: 18 }
  )
})

test('kilometres stay kilometres and meter abbreviations are not mistaken for minutes', () => {
  assert.equal(parseDistance('1.5 km'), 1.5)
  assert.equal(parseDistance('750 m'), 0.75)
  assert.equal(parseDuration('750 m'), null)
  assert.equal(parseDuration('18 km'), null)
  assert.equal(parseDuration('35 min'), 35)
})

test('OCR does not confuse pickup ETA with passenger trip duration', () => {
  assert.equal(extractOcrTripDuration('Pickup time: 6 min\nTrip duration: 25 min'), 25)
  assert.equal(extractOcrTripDuration('وقت الوصول للراكب: ٦ دقائق'), null)
  assert.equal(extractOcrTripDuration('مدة الرحلة: ٤٠ دقيقة'), 40)
})
