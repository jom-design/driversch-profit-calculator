import test from 'node:test'
import assert from 'node:assert/strict'
import { parseUberCardAccessStatus, uberCardAccessState } from '../../src/assistant/uberCardAccess.ts'

const base = { installed: true, enabledInSettings: true, connected: true, consented: true, lastCardAt: 1000, lastReason: 'submitted' }

test('parses a well-formed native status string', () => {
  assert.deepEqual(parseUberCardAccessStatus(JSON.stringify(base)), base)
})

test('rejects malformed or missing status instead of guessing', () => {
  assert.equal(parseUberCardAccessStatus('not json'), null)
  assert.equal(parseUberCardAccessStatus(JSON.stringify({ installed: 'yes' })), null)
  assert.equal(parseUberCardAccessStatus(null), null)
})

test('unknown diagnostic reasons collapse to error and negative timestamps to zero', () => {
  const parsed = parseUberCardAccessStatus({ ...base, lastReason: 'something_new', lastCardAt: -5 })
  assert.equal(parsed.lastReason, 'error')
  assert.equal(parsed.lastCardAt, 0)
})

test('not running outside Android', () => {
  assert.equal(uberCardAccessState(base, false), 'unavailable')
})

test('no status yet is unknown, not enabled', () => {
  assert.equal(uberCardAccessState(null, true), 'unknown')
})

test('service disabled in Android settings is not_enabled even with consent given', () => {
  assert.equal(uberCardAccessState({ ...base, enabledInSettings: false }, true), 'not_enabled')
})

test('enabled in settings but not connected in this process is unavailable', () => {
  assert.equal(uberCardAccessState({ ...base, connected: false }, true), 'unavailable')
})

test('enabled and connected without consent asks for consent and never reports active capture', () => {
  assert.equal(uberCardAccessState({ ...base, consented: false }, true), 'needs_consent')
})

test('enabled, connected and consented is the only enabled state', () => {
  assert.equal(uberCardAccessState(base, true), 'enabled')
})

test('an error reason is reported as error', () => {
  assert.equal(uberCardAccessState({ ...base, lastReason: 'error' }, true), 'error')
})

test('a missing installation is unavailable', () => {
  assert.equal(uberCardAccessState({ ...base, installed: false }, true), 'unavailable')
})

import { diagnosisCode } from '../../src/assistant/uberCardAccess.ts'

test('diagnosis codes map to known stages and never expose free text', () => {
  const withDiag = (diagnosis) => parseUberCardAccessStatus({ ...base, diagnosis })
  assert.equal(diagnosisCode(withDiag('empty_tree')), 'empty_tree')
  assert.equal(diagnosisCode(withDiag('processor_not_relevant')), 'processor_not_relevant')
  assert.equal(diagnosisCode(withDiag('processor_parser_failure')), 'processor_other')
  assert.equal(diagnosisCode(withDiag('something else entirely')), null)
  assert.equal(diagnosisCode(parseUberCardAccessStatus(base)), null)
})

test('optional counters are kept only when they are numbers', () => {
  const parsed = parseUberCardAccessStatus({ ...base, eventsFromUber: 'many', lastNodeCount: 42 })
  assert.equal(parsed.eventsFromUber, undefined)
  assert.equal(parsed.lastNodeCount, 42)
})

test('empty_tree is a known reason and does not collapse to error', () => {
  assert.equal(parseUberCardAccessStatus({ ...base, lastReason: 'empty_tree' }).lastReason, 'empty_tree')
})
