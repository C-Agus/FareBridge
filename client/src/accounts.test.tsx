import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { App } from './App'
import {
  ACCOUNT_NOT_CREATED,
  NOT_SIGNED_IN,
  RIDER,
  SERVER_ERROR,
  SESSION_EXPIRED,
  TOO_MANY_ATTEMPTS,
  UNVERIFIED_REQUEST,
  WRONG_CREDENTIALS,
} from './testApi'

type Reply = { status?: number; json: unknown }

const PASSWORD = 'three small boats'
const NO_CONTENT = { status: 204, json: undefined }

/** Answers each request to an account or session, such as "POST /api/session". */
const api = vi.fn<(request: string, body: unknown, token: string | null) => Reply | Promise<Reply>>()
const requests = () => api.mock.calls.map(([request]) => request).filter((request) => !request.startsWith('GET'))

/** Answers these, and is a guest otherwise. */
function answerWith(answers: Record<string, Reply | Promise<Reply>>) {
  api.mockImplementation((request) => {
    const answer = answers[request] ?? (request === 'GET /api/session' ? NOT_SIGNED_IN : undefined)
    if (answer === undefined) throw new Error(`Unexpected request: ${request}`)
    return answer
  })
}

beforeEach(() => {
  vi.spyOn(console, 'error').mockImplementation(() => {})
  // Between two others, because a browser can have more cookies.
  for (const cookie of ['ANOTHER=1', 'XSRF-TOKEN=the-token', 'LAST=1']) document.cookie = cookie
  answerWith({})
  vi.stubGlobal('fetch', async (path: string, init: RequestInit) => {
    if (path === '/api/health') return Response.json({ status: 'UP' })
    // Otherwise the browser says that it is plain text, which the API refuses.
    if (init.body) expect(new Headers(init.headers).get('Content-Type')).toBe('application/json')
    const body: unknown = typeof init.body === 'string' ? JSON.parse(init.body) : undefined
    const token = new Headers(init.headers).get('X-XSRF-TOKEN')
    const { status = 200, json } = await api(`${init.method} ${path}`, body, token)
    return status === 204 ? new Response(null, { status }) : Response.json(json, { status })
  })
})

afterEach(() => {
  cleanup()
  for (const name of ['XSRF-TOKEN', 'ANOTHER', 'LAST']) document.cookie = `${name}=; Max-Age=0`
  vi.useRealTimers()
  vi.resetAllMocks()
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

async function open(path: string) {
  window.history.replaceState(null, '', path)
  render(<App />)
  await screen.findByRole('navigation')
}

const field = (label: string) =>
  screen.getByLabelText<HTMLInputElement>((text) => text.startsWith(`${label} (required)`))
const type = (label: string, text: string) => fireEvent.change(field(label), { target: { value: text } })
const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))
const errorOf = (label: string) => field(label).labels?.[0]?.querySelector('.field-error')?.textContent.trim() ?? ''
const focusOn = (text: string) => waitFor(() => expect(document.activeElement?.textContent).toBe(text))
const news = (text: string) => waitFor(() => expect(screen.getByRole('banner').querySelector('p')?.textContent).toBe(text))

function fillRegister(changes: { name?: string; email?: string; password?: string } = {}) {
  type('Name', changes.name ?? RIDER.name)
  type('Email', changes.email ?? RIDER.email)
  type('Password', changes.password ?? PASSWORD)
}

function fillSignIn() {
  type('Email', RIDER.email)
  type('Password', PASSWORD)
}

describe('ACC-01: creating an account', () => {
  it('criterion 1: shows the refusal of a taken address, and keeps what was typed', async () => {
    answerWith({ 'POST /api/accounts': ACCOUNT_NOT_CREATED })
    await open('/register')
    fillRegister()
    press('Create account')
    await focusOn(ACCOUNT_NOT_CREATED.json.message)
    expect(field('Email').value).toBe(RIDER.email)
  })

  it('criterion 2: shows the password rule before any mistake', async () => {
    await open('/register')
    const hint = document.getElementById(field('Password').getAttribute('aria-describedby') ?? '')
    expect(hint?.textContent).toContain('Use 12 to 128 characters')
  })

  it.each([
    ['', 'Required: choose a password.'],
    ['a'.repeat(11), 'Use at least 12 characters.'],
    ['🚌'.repeat(11), 'Use at least 12 characters.'], // 22 for JavaScript, 11 for the API.
    ['a'.repeat(129), 'Use at most 128 characters.'],
  ])('criterion 2: refuses the password "%s"', async (password, rule) => {
    await open('/register')
    fillRegister({ password })
    press('Create account')
    expect(errorOf('Password')).toBe(rule)
    expect(field('Password').getAttribute('aria-invalid')).toBe('true')
    expect(document.activeElement).toBe(field('Password'))
    expect(requests()).toEqual([])
    type('Password', PASSWORD)
    expect(errorOf('Password')).toBe('')
  })

  it('criterion 2: announces the rule each time if the focus was already in the field', async () => {
    await open('/register')
    fillRegister({ password: 'short' })
    const form = screen.getByRole('form')
    const announced = () => form.querySelector('[aria-live=polite]')?.textContent
    press('Create account')
    expect(announced()).toBe('') // Read with the label, because the field gets the focus.
    fireEvent.submit(form)
    const first = announced()
    fireEvent.submit(form)
    expect(first?.trim()).toBe('Use at least 12 characters.')
    expect(announced()?.trim()).toBe('Use at least 12 characters.')
    expect(announced()).not.toBe(first)
  })

  it.each(['a'.repeat(12), 'a'.repeat(128), '🚌'.repeat(128)])('accepts the password "%s"', async (password) => {
    answerWith({ 'POST /api/accounts': { status: 201, json: RIDER } })
    await open('/register')
    fillRegister({ password })
    press('Create account')
    await news('Your account is ready, and you’re signed in.')
  })

  it.each([
    [{ name: ' ' }, 'Name', 'Required: enter your name.'],
    [{ email: '' }, 'Email', 'Required: enter your email address.'],
    [{ email: 'dana' }, 'Email', 'Enter an address like name@example.com.'],
  ])('refuses %o', async (changes, label, message) => {
    await open('/register')
    fillRegister(changes)
    press('Create account')
    expect(errorOf(label)).toBe(message)
    expect(document.activeElement).toBe(field(label))
    expect(requests()).toEqual([])
  })

  it('criterion 3: signs the rider in and leaves for the trip search', async () => {
    answerWith({ 'POST /api/accounts': { status: 201, json: RIDER } })
    await open('/register')
    fillRegister()
    press('Create account')
    await focusOn('Where to?')
    expect(api).toHaveBeenLastCalledWith(
      'POST /api/accounts',
      { name: RIDER.name, email: RIDER.email, password: PASSWORD },
      'the-token', // NFR-12
    )
    expect(window.location.pathname).toBe('/')
    expect(document.title).toBe('FareBridge')
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
    expect(screen.queryByRole('link', { name: 'Sign in' })).toBeNull()
  })

  it('sends the form once, however often the button is pressed', async () => {
    answerWith({ 'POST /api/accounts': new Promise(() => {}) })
    await open('/register')
    fillRegister()
    press('Create account')
    press('Create account')
    expect(await screen.findByText('Creating your account…', {}, { timeout: 5000 })).toBeTruthy()
    expect(requests()).toEqual(['POST /api/accounts'])
  })
})

describe('ACC-02: signing in and out', () => {
  it.each([
    ['RIDER', 'Rider'],
    ['OPERATOR_STAFF', 'Operator staff'],
    ['PLATFORM_ADMIN', 'Platform admin'],
  ])('criterion 1: signs in, and then knows the role %s', async (role, words) => {
    const user = { json: { ...RIDER, role } }
    answerWith({ 'POST /api/session': user })
    await open('/sign-in')
    fillSignIn()
    press('Sign in')
    await news('You’re signed in.')
    expect(api).toHaveBeenLastCalledWith('POST /api/session', { email: RIDER.email, password: PASSWORD }, 'the-token')

    answerWith({ 'GET /api/session': user })
    fireEvent.click(screen.getByRole('link', { name: 'Your account' }))
    expect(await screen.findByText(words)).toBeTruthy()
    expect(screen.getByText(RIDER.email)).toBeTruthy()
    expect(document.title).toBe('Your account – FareBridge')
  })

  it.each([
    ['criterion 2: wrong credentials', WRONG_CREDENTIALS, WRONG_CREDENTIALS.json.message],
    ['NFR-10: too many attempts', TOO_MANY_ATTEMPTS, TOO_MANY_ATTEMPTS.json.message],
    ['a role that this client doesn’t know', { json: { ...RIDER, role: 'KING' } }, 'FareBridge isn’t working right now. Try again in a moment.'],
  ])('%s', async (_case, answer, message) => {
    answerWith({ 'POST /api/session': answer })
    await open('/sign-in')
    fillSignIn()
    press('Sign in')
    await focusOn(message)
    expect(screen.getByRole('link', { name: 'Sign in' })).toBeTruthy()

    // The second time too, it is read out.
    const first = document.activeElement
    field('Password').focus()
    press('Sign in')
    await waitFor(() => {
      expect(document.activeElement?.textContent).toBe(message)
      expect(document.activeElement).not.toBe(first)
    })
  })

  it('asks for what is missing', async () => {
    await open('/sign-in')
    press('Sign in')
    expect(errorOf('Email')).toBe('Required: enter your email address.')
    expect(errorOf('Password')).toBe('Required: enter your password.')
    expect(document.activeElement).toBe(field('Email'))
    expect(requests()).toEqual([])
  })

  it('hides the password again before it is sent', async () => {
    answerWith({ 'POST /api/session': WRONG_CREDENTIALS })
    await open('/sign-in')
    fillSignIn()
    fireEvent.click(screen.getByLabelText('Show password'))
    expect(field('Password').type).toBe('text')
    press('Sign in')
    expect(field('Password').type).toBe('password')
    await focusOn(WRONG_CREDENTIALS.json.message)
  })

  it('lets password managers fill in the right thing', async () => {
    await open('/sign-in')
    expect(field('Email').autocomplete).toBe('username')
    expect(field('Password').autocomplete).toBe('current-password')
    fireEvent.click(screen.getByRole('link', { name: 'Create an account' }))
    expect(field('Password').autocomplete).toBe('new-password')
  })

  it.each([
    ['', NO_CONTENT],
    [', also if the session had already ended', SESSION_EXPIRED],
  ])('criterion 3: signs out%s', async (_case, answer) => {
    answerWith({ 'GET /api/session': { json: RIDER }, 'DELETE /api/session': answer })
    await open('/account')
    await screen.findByText(RIDER.email)
    press('Sign out')
    await focusOn('Where to?')
    await news('You’re signed out.')
    expect(api).toHaveBeenLastCalledWith('DELETE /api/session', undefined, 'the-token')
    expect(screen.queryByText(RIDER.email)).toBeNull()
    expect(screen.getByRole('link', { name: 'Sign in' })).toBeTruthy()
  })

  it.each<[string, () => Reply | Promise<Reply>, string]>([
    ['the API fails', () => SERVER_ERROR, SERVER_ERROR.json.message],
    ['the API can’t verify the request', () => UNVERIFIED_REQUEST, UNVERIFIED_REQUEST.json.message],
    [
      'the API can’t be reached',
      () => Promise.reject(new TypeError('Failed to fetch')),
      'FareBridge can’t be reached. Check your connection, then try again.',
    ],
  ])('says that the user is still signed in if %s', async (_case, answer, message) => {
    await open('/sign-in')
    api.mockImplementation((request) => (request === 'DELETE /api/session' ? answer() : { json: RIDER }))
    fillSignIn()
    press('Sign in')
    await focusOn('Where to?')
    press('Sign out')
    await focusOn(`You’re not signed out yet. ${message}`)
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()

    // Not any more once the session has expired and the user has signed in again.
    api.mockReturnValueOnce(SESSION_EXPIRED)
    fireEvent.click(screen.getByRole('link', { name: 'Your account' }))
    await focusOn('Sign in')
    fillSignIn()
    press('Sign in')
    await focusOn('Your account')
    expect(screen.queryByText(/not signed out yet/)).toBeNull()
  })

  it('sends the password exactly as it was typed, and the latest token (NFR-12)', async () => {
    answerWith({ 'POST /api/session': { json: RIDER }, 'DELETE /api/session': NO_CONTENT })
    document.cookie = 'XSRF-TOKEN=a-newer-token'
    await open('/sign-in')
    type('Email', RIDER.email)
    type('Password', ' two spaces ')
    press('Sign in')
    await news('You’re signed in.')
    expect(api).toHaveBeenLastCalledWith(
      'POST /api/session',
      { email: RIDER.email, password: ' two spaces ' },
      'a-newer-token',
    )
    document.cookie = 'XSRF-TOKEN=the-newest-token'
    press('Sign out')
    await news('You’re signed out.')
    expect(api).toHaveBeenLastCalledWith('DELETE /api/session', undefined, 'the-newest-token')
  })

  it('leaves the form out of the Back button after signing in', async () => {
    answerWith({ 'POST /api/session': { json: RIDER } })
    await open('/sign-in')
    const pages = window.history.length
    fillSignIn()
    press('Sign in')
    await focusOn('Where to?')
    expect(window.history.length).toBe(pages)
  })

  it.each(['/sign-in', '/register'])('sends a user who is already signed in away from %s', async (path) => {
    answerWith({ 'GET /api/session': { json: RIDER } })
    await open(path)
    await focusOn('Where to?')
    expect(window.location.pathname).toBe('/')
  })

  it('signing out isn’t undone by a slow answer from before', async () => {
    let answer: (reply: Reply) => void = () => {}
    answerWith({ 'GET /api/session': { json: RIDER }, 'DELETE /api/session': NO_CONTENT })
    await open('/')
    api.mockReturnValueOnce(new Promise<Reply>((resolve) => (answer = resolve)))
    fireEvent.click(screen.getByRole('link', { name: 'Your account' }))
    press('Sign out')
    await news('You’re signed out.')
    answer({ json: RIDER })
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(screen.queryByRole('button', { name: 'Sign out' })).toBeNull()
  })

  it('signing in isn’t undone by a slow answer from before', async () => {
    let answer: (reply: Reply) => void = () => {}
    answerWith({
      'GET /api/session': new Promise<Reply>((resolve) => (answer = resolve)),
      'POST /api/session': { json: RIDER },
    })
    window.history.replaceState(null, '', '/sign-in')
    render(<App />)
    fillSignIn()
    press('Sign in')
    await news('You’re signed in.')
    answer(NOT_SIGNED_IN)
    await new Promise((resolve) => setTimeout(resolve, 20))
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
  })
})

describe('NFR-11, criterion 3: an expired session', () => {
  it('asks to sign in, says why, and then goes back to the page', async () => {
    answerWith({ 'GET /api/session': { json: RIDER }, 'POST /api/session': { json: RIDER } })
    await open('/')
    api.mockReturnValueOnce(SESSION_EXPIRED)
    fireEvent.click(screen.getByRole('link', { name: 'Your account' }))
    await focusOn('Sign in')
    const heading = document.activeElement
    const reason = document.getElementById(heading?.getAttribute('aria-describedby') ?? '')
    expect(reason?.textContent).toBe('Your session has expired. Sign in again to continue')

    fillSignIn()
    press('Sign in')
    await focusOn('Your account')
    expect(await screen.findByText(RIDER.email)).toBeTruthy()
  })

  it('goes back to the page also after creating an account instead', async () => {
    answerWith({ 'POST /api/accounts': { status: 201, json: RIDER } })
    await open('/account')
    await focusOn('Sign in')
    fireEvent.click(screen.getByRole('link', { name: 'Create an account' }))
    fillRegister()
    press('Create account')
    await waitFor(() => expect(window.location.pathname).toBe('/account'))
  })

  it('doesn’t bother a guest who only searches for trips', async () => {
    answerWith({ 'GET /api/session': SESSION_EXPIRED })
    await open('/')
    expect(screen.queryByText(/expired/)).toBeNull()
    expect(screen.getByRole('link', { name: 'Sign in' })).toBeTruthy()
  })

  it('leaves the focus on a message that is there before the heading gets it', async () => {
    answerWith({ 'GET /api/session': { json: RIDER } })
    await open('/')
    api.mockReturnValueOnce(SERVER_ERROR)
    fireEvent.click(screen.getByRole('link', { name: 'Your account' }))
    await focusOn(SERVER_ERROR.json.message)
    await new Promise((resolve) => setTimeout(resolve, 300))
    expect(document.activeElement?.textContent).toBe(SERVER_ERROR.json.message)
    // An API that doesn't answer hasn't signed anybody out.
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
  })

  it('knows the user if only one of two requests was answered', async () => {
    api.mockReturnValueOnce({ json: RIDER }).mockReturnValue(SERVER_ERROR)
    await open('/account')
    expect(await screen.findByText(RIDER.email)).toBeTruthy()
    expect(screen.getByRole('button', { name: 'Sign out' })).toBeTruthy()
  })

  it('isn’t confused with an API that doesn’t answer', async () => {
    answerWith({ 'GET /api/session': SERVER_ERROR })
    await open('/account')
    await focusOn(SERVER_ERROR.json.message)
    expect(window.location.pathname).toBe('/account')

    answerWith({ 'GET /api/session': { json: RIDER } })
    press('Try again')
    expect(await screen.findByText(RIDER.email)).toBeTruthy()
    await focusOn('Your account')
  })
})

describe('NFR-07: Orca reads the heading of a new page', () => {
  it('because a link lets go of the focus at once, before the heading gets it', async () => {
    await open('/')
    const link = screen.getByRole('link', { name: 'Sign in' })
    link.focus()
    fireEvent.click(link)
    expect(document.activeElement).toBe(document.body)
    await focusOn('Sign in')
  })

  it('because a button lets go of the focus before it disappears', async () => {
    answerWith({ 'GET /api/session': { json: RIDER }, 'DELETE /api/session': NO_CONTENT })
    await open('/')
    const button = screen.getByRole('button', { name: 'Sign out' })
    button.focus()
    let wasThere = false
    button.addEventListener('blur', () => (wasThere = button.isConnected))
    fireEvent.click(button)
    await focusOn('Where to?')
    expect(wasThere).toBe(true)
  })
})

it('says so if a page doesn’t exist', async () => {
  await open('/nowhere')
  expect(screen.getByRole('heading', { name: 'Page not found' })).toBeTruthy()
  expect(document.title).toBe('Page not found – FareBridge')
})
