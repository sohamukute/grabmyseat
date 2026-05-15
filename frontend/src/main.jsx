import { useEffect, useRef, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { api, loggedIn, login, logout, stream } from './api.js'
import './style.css'

const EVENT = 1
const MAX_SEATS = 4
const TIERS = ['Premium', 'Gold', 'Silver']

const rupees = (paise) => '₹' + (paise / 100).toLocaleString('en-IN')
const showTime = (iso) => new Date(iso).toLocaleString('en-IN', {
  weekday: 'short', day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit', timeZone: 'Asia/Kolkata',
})
// the permit carries its own expiry: base64url(userId|eventId|expiresAt|id).signature
const permitExpiry = (permit) => {
  const payload = atob(permit.split('.')[0].replace(/-/g, '+').replace(/_/g, '/'))
  return Number(payload.split('|')[2]) * 1000
}

// rows grouped by price, most expensive first, named Premium / Gold / Silver
function tiersOf(seats) {
  const prices = [...new Set(seats.map((s) => s.pricePaise))].sort((a, b) => b - a)
  return prices.map((price, i) => {
    const inTier = seats.filter((s) => s.pricePaise === price)
    const rows = [...new Set(inTier.map((s) => s.rowLabel))].sort()
    return { name: TIERS[i] ?? 'Standard', price, rows, seats: inTier }
  })
}

function App() {
  const [screen, setScreen] = useState('home')
  const [me, setMe] = useState(null)
  const [event, setEvent] = useState(null)
  const [permit, setPermit] = useState('')
  const [picked, setPicked] = useState([])
  const [bookingId, setBookingId] = useState('')
  const [afterLogin, setAfterLogin] = useState('queue')

  const refreshMe = async () => {
    const r = await api('/me')
    if (r.ok) setMe(r.data)
  }

  useEffect(() => {
    api('/events').then((r) => r.ok && setEvent(r.data.find((e) => e.id === EVENT)))
    if (loggedIn()) refreshMe()
  }, [])

  const needLogin = (next) => {
    if (me) return setScreen(next)
    setAfterLogin(next)
    setScreen('login')
  }

  const go = (next) => {
    window.scrollTo(0, 0)
    setScreen(next)
  }

  return (
    <>
      <nav className="nav">
        <button className="nav-mark" onClick={() => go('home')}>
          <svg viewBox="0 0 30 22" aria-hidden="true"><rect x="1" y="1" width="12" height="12" rx="3" /><rect x="17" y="1" width="12" height="12" rx="3" /><path d="M1 20h28" /></svg>
          GrabMySeat
        </button>
        <div className="nav-links">
          {me ? (
            <>
              <button className="nav-link" onClick={() => go('tickets')}>My tickets</button>
              <span className="nav-user">
                {me.username}
                {me.balancePaise != null && <span className="nav-balance">{rupees(me.balancePaise)}</span>}
              </span>
              <button className="nav-link" onClick={() => { logout(); setMe(null); go('home') }}>Sign out</button>
            </>
          ) : (
            <button className="nav-link" onClick={() => needLogin('home')}>Sign in</button>
          )}
        </div>
      </nav>
      <main className="page">
        {screen === 'home' && <Home event={event} onBook={() => needLogin('queue')} />}
        {screen === 'login' && <Login onDone={(user) => { setMe(user); go(afterLogin) }} />}
        {screen === 'queue' && (
          <Queue
            event={event}
            onTurn={(p) => { setPermit(p); setPicked([]); go('seats') }}
            onHome={() => go('home')}
          />
        )}
        {screen === 'seats' && (
          <Seats
            event={event}
            permit={permit}
            picked={picked}
            setPicked={setPicked}
            onContinue={() => go('review')}
            onRequeue={() => go('queue')}
          />
        )}
        {screen === 'review' && (
          <Review
            event={event}
            me={me}
            permit={permit}
            picked={picked}
            onBack={() => go('seats')}
            onRequeue={() => go('queue')}
            onBooked={(id) => { setBookingId(id); go('ticket') }}
          />
        )}
        {screen === 'ticket' && <Ticket id={bookingId} onDone={refreshMe} onTickets={() => go('tickets')} onHome={() => go('home')} />}
        {screen === 'tickets' && <Tickets onHome={() => go('home')} />}
      </main>
    </>
  )
}

function Home({ event, onBook }) {
  const [tiers, setTiers] = useState([])

  useEffect(() => {
    api(`/events/${EVENT}/seats`).then((r) => r.ok && setTiers(tiersOf(r.data)))
  }, [])

  const soldOut = event?.seatsLeft === 0

  return (
    <>
      <section className="hero">
        <div className="hero-text">
          <p className="kicker">Live music · One night only</p>
          <h1 className="hero-title">{event?.name ?? 'Loading...'}</h1>
          {event && (
            <ul className="facts">
              <li>{showTime(event.startsAt)}</li>
              <li>{event.venue}</li>
            </ul>
          )}
          {event && <p className="price">From <b>{rupees(event.fromPaise)}</b></p>}
          <div className="cta">
            <button className="pill" onClick={onBook} disabled={!event || soldOut}>{soldOut ? 'Sold out' : 'Book tickets'}</button>
            {event && !soldOut && event.seatsLeft <= 20 && <span className="hurry">Only {event.seatsLeft} seats left</span>}
          </div>
        </div>
        <img className="hero-photo" src="/hero.jpg" alt="Crowd at a live show" />
      </section>

      <section className="info">
        <div className="card">
          <h2 className="card-title">Ticket prices</h2>
          {tiers.map((t) => (
            <div className="tier-line" key={t.name}>
              <span><b>{t.name}</b> <span className="muted">Rows {t.rows[0]} to {t.rows[t.rows.length - 1]}</span></span>
              <span>{rupees(t.price)}</span>
            </div>
          ))}
        </div>
        <div className="card">
          <h2 className="card-title">How booking works</h2>
          <ol className="steps">
            <li><b>Join the queue.</b> Everyone is let in by the time they joined.</li>
            <li><b>Pick your seats.</b> You get 10 minutes to choose up to {MAX_SEATS}.</li>
            <li><b>Pay from your wallet.</b> Your ticket is confirmed in a few seconds.</li>
          </ol>
        </div>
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
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)

  const submit = async (e) => {
    e.preventDefault()
    setBusy(true)
    setError('')
    login(username, password)
    const r = await api('/me')
    setBusy(false)
    if (r.ok) return onDone(r.data)
    logout()
    setError(r.status === 401 ? 'Wrong username or password.' : 'Could not reach the server. Try again.')
  }

  return (
    <form className="panel form" onSubmit={submit}>
      <h1 className="panel-title">Sign in to book</h1>
      <label>Username<input value={username} onChange={(e) => setUsername(e.target.value)} required autoComplete="username" /></label>
      <label>Password<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required autoComplete="current-password" /></label>
      {error && <p className="error">{error}</p>}
      <button className="pill" disabled={busy}>{busy ? 'Signing in...' : 'Sign in'}</button>
      <p className="muted small">Demo accounts: user1 to user200, password pass</p>
    </form>
  )
}

function Queue({ event, onTurn, onHome }) {
  const [position, setPosition] = useState(null)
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
      onTurn(p)
    }

    const run = async () => {
      const r = await api(`/events/${EVENT}/waiting-room/join`, { method: 'POST' })
      if (!r.ok) return setError(r.data?.error || 'Could not join the queue. Try again.')
      setPosition(r.data.position)
      if (r.data.permit) return admit(r.data.permit)

      try {
        await stream(`/events/${EVENT}/waiting-room/stream`, (type, data) => {
          if (type === 'position') setPosition(Number(data))
          if (type === 'admitted') admit(data)
          if (type === 'sold_out') {
            stopped = true
            ctl.abort()
            setError('sold out')
          }
        }, ctl.signal)
      } catch {
        // connection dropped, keep checking below
      }
      if (stopped) return
      timer = setInterval(async () => {
        const p = await api(`/events/${EVENT}/waiting-room/permit`)
        if (p.ok && p.data?.permit) admit(p.data.permit)
      }, 5000)
    }
    run()

    return () => {
      stopped = true
      ctl.abort()
      clearInterval(timer)
    }
  }, [])

  if (error) {
    return (
      <div className="room">
        <p className="room-title">{error === 'sold out' ? 'Sold out' : 'Something went wrong'}</p>
        <p>{error === 'sold out' ? 'Every seat for this show has been booked.' : error}</p>
        <button className="pill light" onClick={onHome}>Back to the show</button>
      </div>
    )
  }

  const ahead = position == null ? null : Math.max(position - 1, 0)
  // a batch of up to 100 people goes in every 5 seconds
  const waitSec = ahead == null ? 0 : Math.ceil((ahead + 1) / 100) * 5
  return (
    <div className="room">
      <p className="room-kicker">{event?.name}</p>
      <p className="room-title">You are in the queue</p>
      <div className="room-stats">
        <div><span className="room-clock">{ahead ?? '...'}</span><span>people ahead of you</span></div>
        <div><span className="room-clock">{waitSec < 60 ? '< 1' : Math.round(waitSec / 60)}</span><span>min estimated wait</span></div>
      </div>
      <p>We will take you to seat selection the moment it is your turn. Keep this page open. Refreshing will not lose your place.</p>
    </div>
  )
}

function Countdown({ permit, onExpired }) {
  const end = permitExpiry(permit)
  const [left, setLeft] = useState(end - Date.now())

  useEffect(() => {
    const t = setInterval(() => {
      const l = end - Date.now()
      setLeft(l)
      if (l <= 0) {
        clearInterval(t)
        onExpired()
      }
    }, 1000)
    return () => clearInterval(t)
  }, [permit])

  const s = Math.max(0, Math.floor(left / 1000))
  return (
    <span className={s < 60 ? 'timer urgent' : 'timer'}>
      {Math.floor(s / 60)}:{String(s % 60).padStart(2, '0')} left to book
    </span>
  )
}

function Expired({ onRequeue }) {
  return (
    <div className="room">
      <p className="room-title">Your time ran out</p>
      <p>Your seats were not booked. Join the queue again to try once more.</p>
      <button className="pill light" onClick={onRequeue}>Join the queue again</button>
    </div>
  )
}

function ShowHeader({ event, permit, onExpired, title }) {
  return (
    <header className="show-head">
      <div>
        <h1 className="page-title">{title}</h1>
        {event && <p className="muted">{event.name} · {showTime(event.startsAt)} · {event.venue}</p>}
      </div>
      <Countdown permit={permit} onExpired={onExpired} />
    </header>
  )
}

function Seats({ event, permit, picked, setPicked, onContinue, onRequeue }) {
  const [seats, setSeats] = useState([])
  const [note, setNote] = useState('')
  const [expired, setExpired] = useState(false)

  const load = async () => {
    const r = await api(`/events/${EVENT}/seats`)
    if (!r.ok) return
    setSeats(r.data)
    // drop picks someone else booked in the meantime
    const open = new Set(r.data.filter((s) => s.status === 'AVAILABLE').map((s) => s.id))
    setPicked((p) => p.filter((s) => open.has(s.id)))
  }

  useEffect(() => {
    load()
    const t = setInterval(load, 5000)
    return () => clearInterval(t)
  }, [])

  if (expired) return <Expired onRequeue={onRequeue} />

  const toggle = (seat) => {
    setNote('')
    if (picked.some((s) => s.id === seat.id)) return setPicked(picked.filter((s) => s.id !== seat.id))
    if (picked.length === MAX_SEATS) return setNote(`You can book up to ${MAX_SEATS} seats.`)
    setPicked([...picked, seat])
  }

  const total = picked.reduce((sum, s) => sum + s.pricePaise, 0)

  return (
    <>
      <ShowHeader event={event} permit={permit} onExpired={() => setExpired(true)} title="Pick your seats" />
      <div className="map-panel">
        <div className="stage">Stage</div>
        {tiersOf(seats).map((tier) => {
          const rows = {}
          for (const s of tier.seats) (rows[s.rowLabel] ??= []).push(s)
          return (
            <div className="tier" key={tier.name}>
              <p className="tier-name">{tier.name} · {rupees(tier.price)}</p>
              {tier.rows.map((label) => (
                <div className="row" key={label}>
                  <span className="row-label">{label}</span>
                  {rows[label].sort((a, b) => a.number - b.number).map((s) => {
                    const open = s.status === 'AVAILABLE'
                    const mine = picked.some((p) => p.id === s.id)
                    return (
                      <button
                        key={s.id}
                        className={mine ? 'seat yours' : open ? 'seat' : 'seat taken'}
                        disabled={!open}
                        aria-pressed={mine}
                        aria-label={`Seat ${label}${s.number}, ${rupees(s.pricePaise)}${open ? '' : ', sold'}`}
                        onClick={() => toggle(s)}
                      >{s.number}</button>
                    )
                  })}
                </div>
              ))}
            </div>
          )
        })}
        <div className="legend">
          <span><i className="seat-dot" /> Available</span>
          <span><i className="seat-dot yours" /> Selected</span>
          <span><i className="seat-dot taken" /> Sold</span>
        </div>
      </div>
      {note && <p className="error">{note}</p>}
      <div className="book-bar">
        <span className="book-summary">
          {picked.length === 0
            ? `Pick up to ${MAX_SEATS} seats`
            : <>{picked.map((s) => s.rowLabel + s.number).join(', ')} <b>{rupees(total)}</b></>}
        </span>
        <button className="pill" onClick={onContinue} disabled={picked.length === 0}>Continue</button>
      </div>
    </>
  )
}

function Review({ event, me, permit, picked, onBack, onRequeue, onBooked }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [expired, setExpired] = useState(false)
  // same requestId if Pay is pressed again for the same seats, so a retry never books twice
  const requestId = useRef(crypto.randomUUID())

  if (expired) return <Expired onRequeue={onRequeue} />

  const total = picked.reduce((sum, s) => sum + s.pricePaise, 0)
  const short = me?.balancePaise != null && me.balancePaise < total

  const pay = async () => {
    setBusy(true)
    setError('')
    const r = await api('/bookings', {
      method: 'POST',
      headers: { 'X-Permit': permit },
      body: { eventId: EVENT, seatIds: picked.map((s) => s.id), requestId: requestId.current },
    })
    setBusy(false)
    if (r.status === 202) return onBooked(r.data.bookingId)
    if (r.status === 403) return onRequeue()
    if (r.status === 409 && r.data?.error?.includes('queue')) return onRequeue()
    setError(r.status === 0 ? 'No connection. Press Pay again, you will not be charged twice.' : r.data?.error || 'Something went wrong. Try again.')
  }

  return (
    <>
      <ShowHeader event={event} permit={permit} onExpired={() => setExpired(true)} title="Review and pay" />
      <div className="review">
        <div className="card">
          <h2 className="card-title">Your seats</h2>
          {picked.map((s) => (
            <div className="tier-line" key={s.id}>
              <span>Seat <b>{s.rowLabel}{s.number}</b></span>
              <span>{rupees(s.pricePaise)}</span>
            </div>
          ))}
          <div className="tier-line total"><span>Total</span><span>{rupees(total)}</span></div>
          <button className="link" onClick={onBack}>Change seats</button>
        </div>
        <div className="card">
          <h2 className="card-title">Payment</h2>
          <div className="tier-line">
            <span>Wallet balance</span>
            <span>{me?.balancePaise != null ? rupees(me.balancePaise) : 'Not available'}</span>
          </div>
          {short && <p className="error">Your wallet does not have enough for these seats. Pick fewer or cheaper seats.</p>}
          {error && <p className="error">{error}</p>}
          <button className="pill wide" onClick={pay} disabled={busy || short}>{busy ? 'Paying...' : `Pay ${rupees(total)}`}</button>
          <p className="muted small">Seats are yours only after payment. If anything fails you are refunded automatically.</p>
        </div>
      </div>
    </>
  )
}

function Ticket({ id, onDone, onTickets, onHome }) {
  const [booking, setBooking] = useState(null)

  useEffect(() => {
    const check = async () => {
      const r = await api('/bookings/' + id)
      if (!r.ok) return
      setBooking(r.data)
      if (r.data.status !== 'PENDING') {
        clearInterval(timer)
        onDone()
      }
    }
    const timer = setInterval(check, 1500)
    check()
    return () => clearInterval(timer)
  }, [id])

  if (!booking || booking.status === 'PENDING') {
    return (
      <div className="panel center">
        <div className="spinner" />
        <h1 className="panel-title">Confirming your booking</h1>
        <p className="muted">This takes a few seconds. You can leave this page, your ticket will show up in My tickets.</p>
      </div>
    )
  }

  if (booking.status === 'CANCELLED') {
    return (
      <div className="panel">
        <h1 className="panel-title">Payment did not go through</h1>
        <p>Your seats were released. If any money left your wallet, it has been refunded.</p>
        <button className="pill" onClick={onHome}>Back to the show</button>
      </div>
    )
  }

  return (
    <div className="ticket-wrap">
      <p className="kicker">Booking confirmed</p>
      <h1 className="page-title">You are going!</h1>
      <TicketCard booking={booking} />
      <div className="cta">
        <button className="pill" onClick={onTickets}>My tickets</button>
        <button className="pill ghost" onClick={onHome}>Back to home</button>
      </div>
    </div>
  )
}

function TicketCard({ booking }) {
  const label = { CONFIRMED: 'Confirmed', PENDING: 'Processing', CANCELLED: 'Cancelled' }[booking.status]
  return (
    <article className={'ticket ' + booking.status.toLowerCase()}>
      <div className="ticket-main">
        <p className="ticket-event">{booking.eventName}</p>
        <p className="muted">{showTime(booking.startsAt)} · {booking.venue}</p>
        <div className="ticket-facts">
          <div><span>Seats</span><b>{booking.seats.length ? booking.seats.join(', ') : 'Released'}</b></div>
          <div><span>Paid</span><b>{rupees(booking.amountPaise)}</b></div>
        </div>
      </div>
      <div className="ticket-stub">
        <span className="badge">{label}</span>
        <span className="muted small">Booking ID</span>
        <b className="mono">{booking.id.slice(0, 8).toUpperCase()}</b>
      </div>
    </article>
  )
}

function Tickets({ onHome }) {
  const [list, setList] = useState(null)

  useEffect(() => {
    api('/bookings').then((r) => r.ok && setList(r.data))
  }, [])

  return (
    <>
      <h1 className="page-title">My tickets</h1>
      {list === null && <p className="muted">Loading...</p>}
      {list?.length === 0 && (
        <div className="panel">
          <p>No tickets yet.</p>
          <button className="pill" onClick={onHome}>Find a show</button>
        </div>
      )}
      <div className="ticket-list">
        {list?.map((b) => <TicketCard key={b.id} booking={b} />)}
      </div>
    </>
  )
}

createRoot(document.getElementById('root')).render(<App />)
