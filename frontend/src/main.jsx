import { useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { api, loggedIn, login, stream } from './api.js'
import './style.css'

const EVENT = 1

function App() {
  const [screen, setScreen] = useState('landing')
  const [permit, setPermit] = useState('')
  const [bookingId, setBookingId] = useState('')

  return (
    <>
      <nav className="nav">
        <span className="nav-mark">
          <svg viewBox="0 0 30 22" aria-hidden="true"><rect x="1" y="1" width="12" height="12" rx="3" /><rect x="17" y="1" width="12" height="12" rx="3" /><path d="M1 20h28" /></svg>
          GrabMySeat
        </span>
      </nav>
      <main className="page">
        {screen === 'landing' && <Landing onJoin={() => setScreen(loggedIn() ? 'waiting' : 'login')} />}
        {screen === 'login' && <Login onDone={() => setScreen('waiting')} />}
        {screen === 'waiting' && (
          <Waiting
            onPermit={(p) => { setPermit(p); setScreen('seats') }}
            onLoginAgain={() => setScreen('login')}
          />
        )}
        {screen === 'seats' && <Seats permit={permit} onBooked={(id) => { setBookingId(id); setScreen('status') }} />}
        {screen === 'status' && <Status id={bookingId} />}
      </main>
    </>
  )
}

function Landing({ onJoin }) {
  const [left, setLeft] = useState(null)

  useEffect(() => {
    api('/events').then((r) => {
      const event = r.ok && r.data.find((e) => e.id === EVENT)
      if (event) setLeft(event.seatsLeft)
    })
  }, [])

  return (
    <>
      <section className="hero">
        <div className="hero-text">
          <p className="kicker">Tonight only</p>
          <h1 className="hero-title">Flash Sale Night</h1>
          <p className="intro">Sixty seats, one queue. Join the waiting room, wait for your turn, then pick up to four seats.</p>
          <p className="left">{left === null ? 'Loading seats...' : left + ' seats left'}</p>
          <button className="pill" onClick={onJoin} disabled={left === 0}>{left === 0 ? 'Sold out' : 'Join'}</button>
        </div>
        <img className="hero-photo" src="/hero.jpg" alt="Crowd at a live show" />
      </section>
      <section className="strip">
        <img src="/jazz.jpg" alt="" />
        <img src="/brass.jpg" alt="" />
        <img src="/raunak.jpg" alt="" />
      </section>
      <p className="credits">Photos: Simon Leloup, Erased Studio; C. Reign, Jazz Standard; Francesco Gioia; Saturate Designs</p>
    </>
  )
}

function Login({ onDone }) {
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')

  const submit = (e) => {
    e.preventDefault()
    login(username, password)
    onDone()
  }

  return (
    <form className="panel form" onSubmit={submit}>
      <h2 className="panel-title">Sign in</h2>
      <label>Username<input value={username} onChange={(e) => setUsername(e.target.value)} required autoComplete="username" /></label>
      <label>Password<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" /></label>
      <button className="pill">Continue</button>
    </form>
  )
}

function Waiting({ onPermit, onLoginAgain }) {
  const [position, setPosition] = useState(null)
  const [permit, setPermit] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    const ctl = new AbortController()
    let stopped = false
    let timer

    const admit = (p) => {
      if (stopped) return
      stopped = true
      ctl.abort()
      clearInterval(timer)
      setPermit(p)
    }

    const run = async () => {
      const r = await api(`/events/${EVENT}/waiting-room/join`, { method: 'POST' })
      if (r.status === 401) return setError('login')
      if (!r.ok) return setError(r.data?.error || 'Could not join the waiting room.')
      setPosition(r.data.position)
      if (r.data.permit) return admit(r.data.permit)

      try {
        await stream(`/events/${EVENT}/waiting-room/stream`, (event, data) => {
          if (event === 'position') setPosition(Number(data))
          if (event === 'admitted') admit(data)
          if (event === 'sold_out') {
            stopped = true
            ctl.abort()
            setError('Sold out. Every seat is taken.')
          }
        }, ctl.signal)
      } catch {
        // stream dropped, fall back to polling below
      }
      if (stopped) return
      timer = setInterval(async () => {
        const p = await api(`/events/${EVENT}/waiting-room/permit`)
        if (p.ok && p.data?.permit) admit(p.data.permit)
      }, 10000)
    }
    run()

    return () => {
      stopped = true
      ctl.abort()
      clearInterval(timer)
    }
  }, [])

  if (error === 'login') {
    return (
      <div className="room">
        <p>Wrong username or password.</p>
        <button className="pill light" onClick={onLoginAgain}>Try again</button>
      </div>
    )
  }
  if (error) return <div className="room"><p>{error}</p></div>
  if (permit) {
    return (
      <div className="room">
        <p className="room-title">Your turn</p>
        <p>Pick your seats now. They are not held until you press Book.</p>
        <button className="pill light" onClick={() => onPermit(permit)}>Pick seats</button>
      </div>
    )
  }
  return (
    <div className="room">
      <p className="room-clock">{position ?? '...'}</p>
      <p><b>Your place in line.</b> Keep this page open, it updates on its own.</p>
    </div>
  )
}

function Seats({ permit, onBooked }) {
  const [seats, setSeats] = useState([])
  const [picked, setPicked] = useState([])
  const [message, setMessage] = useState('')
  const [busy, setBusy] = useState(false)
  // same requestId when the same pick is retried, so the server can spot the repeat
  const requestId = useRef(null)

  const load = async () => {
    const r = await api(`/events/${EVENT}/seats`)
    if (r.ok) setSeats(r.data)
  }

  useEffect(() => { load() }, [])

  const toggle = (id) => {
    requestId.current = null
    setPicked((p) => (p.includes(id) ? p.filter((x) => x !== id) : p.length < 4 ? [...p, id] : p))
  }

  const book = async () => {
    if (!requestId.current) requestId.current = crypto.randomUUID()
    setBusy(true)
    setMessage('')
    const r = await api('/bookings', {
      method: 'POST',
      headers: { 'X-Permit': permit },
      body: { eventId: EVENT, seatIds: picked, requestId: requestId.current },
    })
    setBusy(false)
    if (r.status === 202) return onBooked(r.data.bookingId)
    if (r.status === 409) {
      setMessage(r.data?.error || 'Those seats were just taken.')
      requestId.current = null
      setPicked([])
      load()
      return
    }
    setMessage(r.data?.error || 'Something went wrong. Press Book again.')
  }

  const rows = {}
  for (const s of seats) (rows[s.rowLabel] ??= []).push(s)

  return (
    <>
      <h1 className="page-title">Pick your seats</h1>
      <div className="map-panel">
        <div className="stage" />
        {Object.keys(rows).sort().map((label) => (
          <div className="row" key={label}>
            <span className="row-label">{label}</span>
            {rows[label].sort((a, b) => a.number - b.number).map((s) => {
              const open = s.status === 'AVAILABLE'
              const mine = picked.includes(s.id)
              return (
                <button
                  key={s.id}
                  className={mine ? 'seat yours' : open ? 'seat' : 'seat taken'}
                  disabled={!open}
                  aria-pressed={mine}
                  title={label + s.number}
                  onClick={() => toggle(s.id)}
                >{s.number}</button>
              )
            })}
          </div>
        ))}
      </div>
      {message && <p className="error">{message}</p>}
      <div className="book-bar">
        <span className="book-summary">{picked.length} of 4 seats picked</span>
        <button className="pill" onClick={book} disabled={busy || picked.length === 0}>{busy ? 'Booking...' : 'Book'}</button>
      </div>
    </>
  )
}

function Status({ id }) {
  const [booking, setBooking] = useState(null)

  useEffect(() => {
    const timer = setInterval(async () => {
      const r = await api('/bookings/' + id)
      if (!r.ok) return
      setBooking(r.data)
      if (r.data.status === 'CONFIRMED' || r.data.status === 'CANCELLED') clearInterval(timer)
    }, 1000)
    return () => clearInterval(timer)
  }, [id])

  return (
    <div className="panel">
      <p className="panel-kicker">Booking {id}</p>
      <h1 className="panel-title">{booking ? booking.status : 'Checking...'}</h1>
      {booking && <p>Saga state: <b>{booking.sagaState}</b></p>}
      {booking?.status === 'CONFIRMED' && <p>Your seats are yours. See you at the show.</p>}
      {booking?.status === 'CANCELLED' && <p>The booking did not go through. The seats were released and any payment was refunded.</p>}
    </div>
  )
}

createRoot(document.getElementById('root')).render(<App />)
