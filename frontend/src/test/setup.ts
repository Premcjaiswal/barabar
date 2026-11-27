import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'

// The test browser has no layout, so it cannot scroll; the router asks it to on every navigation.
window.scrollTo = () => {}

afterEach(() => {
  cleanup()
})
