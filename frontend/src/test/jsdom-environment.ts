import type { Environment } from 'vitest/environments'
import { builtinEnvironments } from 'vitest/environments'

/**
 * The usual jsdom test environment, except that AbortController and AbortSignal stay
 * Node's own.
 *
 * jsdom brings its own versions of the two, and the router passes such a signal to
 * `new Request(...)`. Request is Node's (jsdom has none), and from Node 24 it refuses a
 * signal that is not Node's own, which broke every test that navigates. A real browser has
 * one AbortSignal, so keeping one here is also the more faithful set-up.
 */
const environment: Environment = {
  name: 'jsdom-with-native-abort',
  transformMode: 'web',
  async setup(global, options) {
    const { AbortController, AbortSignal } = global
    const jsdom = await builtinEnvironments.jsdom.setup(global, options)
    global.AbortController = AbortController
    global.AbortSignal = AbortSignal
    return jsdom
  },
}

export default environment
