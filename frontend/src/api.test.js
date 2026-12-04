import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApiError, createSession, getProfile } from './api.js';

const credentials = { username: 'student@example.test', password: 'sample-password' };

afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

describe('RP-Cloud API client', () => {
  it('uses the authenticated student profile endpoint with Basic Auth', async () => {
    const profile = { student_id: 42, full_name: 'Test Student' };
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify(profile), { status: 200 }),
    );
    vi.stubGlobal('fetch', fetchMock);

    await expect(getProfile(credentials)).resolves.toEqual(profile);

    const [url, options] = fetchMock.mock.calls[0];
    expect(url).toBe('/students/me');
    expect(options.headers.get('Authorization')).toBe(
      `Basic ${btoa('student@example.test:sample-password')}`,
    );
  });

  it('submits only the selected tool to the authenticated session endpoint', async () => {
    const result = { success: true, status: 'REQUESTED', message: 'Request received.' };
    const fetchMock = vi.fn().mockResolvedValue(
      new Response(JSON.stringify(result), { status: 200 }),
    );
    vi.stubGlobal('fetch', fetchMock);

    await expect(createSession(credentials, 'MATLAB')).resolves.toEqual(result);

    const [url, options] = fetchMock.mock.calls[0];
    expect(url).toBe('/sessions');
    expect(options.method).toBe('POST');
    expect(options.headers.get('Content-Type')).toBe('application/json');
    expect(JSON.parse(options.body)).toEqual({ tool: 'MATLAB' });
  });

  it('surfaces capacity conflicts returned by the service', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ message: 'No license capacity is available.' }), { status: 409 }),
    ));

    await expect(createSession(credentials, 'MATLAB')).rejects.toMatchObject({
      name: 'ApiError',
      status: 409,
      message: 'No license capacity is available.',
    });
  });

  it('does not expose raw HTML error pages to the user', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(
      new Response('<html><body>Internal Server Error</body></html>', { status: 500 }),
    ));

    await expect(getProfile(credentials)).rejects.toMatchObject({
      status: 500,
      message: expect.stringContaining('service encountered an error'),
    });
  });

  it.each([
    [400, 'Check the submitted information.'],
    [401, 'Email or password is incorrect.'],
    [403, 'does not have permission'],
    [404, 'could not be found'],
    [500, 'encountered an error'],
  ])('provides a useful fallback message for HTTP %s', async (status, expectedText) => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('', { status })));

    await expect(getProfile(credentials)).rejects.toMatchObject({
      name: 'ApiError',
      status,
      message: expect.stringContaining(expectedText),
    });
  });

  it('turns network failures into a user-facing connection error', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Network unavailable')));

    await expect(getProfile(credentials)).rejects.toMatchObject({
      name: 'ApiError',
      message: expect.stringContaining('Unable to connect'),
    });
  });

  it('times out requests that do not receive a response', async () => {
    vi.useFakeTimers();
    vi.stubGlobal('fetch', vi.fn((url, options) => new Promise((resolve, reject) => {
      options.signal.addEventListener('abort', () => reject(new DOMException('Aborted', 'AbortError')));
    })));

    const request = getProfile(credentials);
    const rejection = expect(request).rejects.toMatchObject({
      name: 'ApiError',
      message: expect.stringContaining('too long to respond'),
    });
    await vi.advanceTimersByTimeAsync(12001);
    await rejection;
  });
});
