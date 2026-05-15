// kept for this tab only, so a refresh does not sign you out
let auth = sessionStorage.getItem('auth') || ''

export function login(username, password) {
  auth = 'Basic ' + btoa(username + ':' + password)
  sessionStorage.setItem('auth', auth)
}

export function logout() {
  auth = ''
  sessionStorage.removeItem('auth')
}

export function loggedIn() {
  return auth !== ''
}

// status 0 means the request never reached the server
export async function api(path, { method = 'GET', body, headers = {} } = {}) {
  const all = { ...headers, Authorization: auth }
  if (body) all['Content-Type'] = 'application/json'
  try {
    const res = await fetch('/api' + path, { method, headers: all, body: body && JSON.stringify(body) })
    const data = await res.json().catch(() => null)
    return { ok: res.ok, status: res.status, data }
  } catch {
    return { ok: false, status: 0, data: null }
  }
}

// EventSource cannot send the Authorization header, so read the stream by hand
export async function stream(path, onEvent, signal) {
  const res = await fetch('/api' + path, { headers: { Authorization: auth, Accept: 'text/event-stream' }, signal })
  if (!res.ok) throw new Error('stream failed ' + res.status)
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
  let buf = ''
  let event = 'message'
  let data = []
  while (true) {
    const { value, done } = await reader.read()
    if (done) return
    buf += value
    const lines = buf.split(/\r?\n/)
    buf = lines.pop()
    for (const line of lines) {
      if (line === '') {
        if (data.length) onEvent(event, data.join('\n'))
        event = 'message'
        data = []
      } else if (line.startsWith('event:')) {
        event = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        data.push(line.slice(5).replace(/^ /, ''))
      }
    }
  }
}
