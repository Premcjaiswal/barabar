import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError, http } from './api'

/** Stubs fetch to resolve with a Response, or to reject with anything else. */
function mockFetch(outcome: unknown) {
  const fn = vi.fn(async () => {
    if (!(outcome instanceof Response)) throw outcome
    return outcome
  })
  vi.stubGlobal('fetch', fn)
  return fn
}

function json(status: number, body: unknown, contentType = 'application/json') {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': contentType } })
}

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('http', () => {
  it('returns the parsed body on success', async () => {
    mockFetch(json(200, { status: 'UP' }))
    await expect(http('/actuator/health')).resolves.toEqual({ status: 'UP' })
  })

  it('returns undefined for 204 No Content', async () => {
    mockFetch(new Response(null, { status: 204 }))
    await expect(http('/x', { method: 'DELETE' })).resolves.toBeUndefined()
  })

  it('returns undefined for any other success with an empty body, such as 202 Accepted', async () => {
    mockFetch(new Response(null, { status: 202 }))
    await expect(http('/x', { method: 'POST' })).resolves.toBeUndefined()
  })

  it('sends JSON bodies with the right headers', async () => {
    const fetchMock = mockFetch(json(201, { id: 1 }))
    await api.post('/circles', { name: 'Goa' }, { 'Idempotency-Key': 'abc' })

    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('/api/v1/circles')
    expect(init.method).toBe('POST')
    expect(init.body).toBe('{"name":"Goa"}')
    expect(init.headers).toMatchObject({
      Accept: 'application/json',
      'Content-Type': 'application/json',
      'Idempotency-Key': 'abc',
    })
  })

  it('turns a problem response into an ApiError with code, detail, field errors and request id', async () => {
    mockFetch(
      json(
        400,
        {
          type: 'about:blank',
          title: 'Validation failed',
          status: 400,
          code: 'VALIDATION_FAILED',
          detail: 'One or more fields are invalid.',
          fieldErrors: [{ field: 'amountMinor', message: 'must be at least 1' }],
          requestId: 'b1f0c2e4aa11',
        },
        'application/problem+json',
      ),
    )

    const error = await api.get('/anything').catch((e: unknown) => e)
    expect(error).toBeInstanceOf(ApiError)
    const apiError = error as ApiError
    expect(apiError.status).toBe(400)
    expect(apiError.code).toBe('VALIDATION_FAILED')
    expect(apiError.message).toBe('One or more fields are invalid.')
    expect(apiError.requestId).toBe('b1f0c2e4aa11')
    expect(apiError.fieldMessage('amountMinor')).toBe('must be at least 1')
    expect(apiError.fieldMessage('other')).toBeUndefined()
    expect(apiError.isNetworkError).toBe(false)
  })

  it('copes with an error page that is not JSON', async () => {
    mockFetch(new Response('<html>Bad Gateway</html>', { status: 502 }))
    const error = (await http('/x').catch((e: unknown) => e)) as ApiError
    expect(error.status).toBe(502)
    expect(error.code).toBe('UNEXPECTED_RESPONSE')
    expect(error.message).toBe('Something went wrong. Please try again.')
    expect(error.fieldErrors).toEqual([])
  })

  it('ignores malformed field errors instead of crashing', async () => {
    mockFetch(json(400, { code: 'VALIDATION_FAILED', fieldErrors: [{ field: 1 }, 'nope', null] }))
    const error = (await http('/x').catch((e: unknown) => e)) as ApiError
    expect(error.fieldErrors).toEqual([])
  })

  it('reports a network failure as NETWORK_ERROR', async () => {
    mockFetch(new TypeError('Failed to fetch'))
    const error = (await http('/x').catch((e: unknown) => e)) as ApiError
    expect(error).toBeInstanceOf(ApiError)
    expect(error.isNetworkError).toBe(true)
    expect(error.status).toBe(0)
  })

  it('lets an abort pass through untouched', async () => {
    const abort = new DOMException('Aborted', 'AbortError')
    mockFetch(abort)
    const error = await http('/x').catch((e: unknown) => e)
    expect(error).toBe(abort)
    expect(error).not.toBeInstanceOf(ApiError)
  })
})
