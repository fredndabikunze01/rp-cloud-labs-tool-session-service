import { useEffect, useRef, useState } from 'react';
import {
  ApiError,
  createSession,
  getProfile,
  getSessions,
  getTools,
} from './api.js';

const navigation = [
  { id: 'dashboard', label: 'Dashboard', icon: 'D' },
  { id: 'tools', label: 'Learning tools', icon: 'T' },
  { id: 'request', label: 'Request session', icon: '+' },
  { id: 'sessions', label: 'My sessions', icon: 'S' },
  { id: 'profile', label: 'My profile', icon: 'P' },
];

const validPages = navigation.map(({ id }) => id);

function getInitialPage() {
  const page = window.location.hash.slice(1);
  return validPages.includes(page) ? page : 'dashboard';
}

function displayValue(value, fallback = 'Not provided') {
  return value === null || value === undefined || value === '' ? fallback : value;
}

function formatDate(value) {
  if (!value) return 'Not started';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? 'Not started'
    : new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}

function getStatusLabel(status) {
  const labels = {
    REQUESTED: 'Pending',
    APPROVED: 'Approved',
    ACTIVE: 'Active',
    REJECTED: 'Rejected',
    COMPLETED: 'Completed',
    ENDED: 'Ended',
  };
  return labels[String(status || '').toUpperCase()] || displayValue(status, 'Unknown');
}

function StatusBadge({ status }) {
  const normalizedStatus = String(status || 'unknown').toLowerCase();
  return (
    <span className={`status-badge status-${normalizedStatus}`}>
      <span className="status-dot" aria-hidden="true" />
      {getStatusLabel(status)}
    </span>
  );
}

function PageHeading({ eyebrow, title, description, action }) {
  return (
    <div className="page-heading">
      <div>
        <p className="eyebrow">{eyebrow}</p>
        <h1>{title}</h1>
        {description && <p className="page-description">{description}</p>}
      </div>
      {action}
    </div>
  );
}

function EmptyState({ title, description, action }) {
  return (
    <div className="empty-state">
      <span className="empty-state-mark" aria-hidden="true">—</span>
      <h3>{title}</h3>
      <p>{description}</p>
      {action}
    </div>
  );
}

function StatCard({ label, value, caption, tone = 'blue', icon }) {
  return (
    <article className="stat-card">
      <div className={`stat-icon stat-icon-${tone}`} aria-hidden="true">{icon}</div>
      <p className="stat-label">{label}</p>
      <p className="stat-value">{value}</p>
      <p className="stat-caption">{caption}</p>
    </article>
  );
}

function LoginPage({ onLogin, isLoading, error }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');

  function submit(event) {
    event.preventDefault();
    onLogin(email.trim(), password);
  }

  return (
    <main className="login-shell">
      <section className="login-card" aria-labelledby="login-title">
        <a className="brand login-brand" href="#dashboard" aria-label="RP-Cloud Labs">
          <span className="brand-mark">R</span>
          <span>RP-Cloud <strong>Labs</strong></span>
        </a>
        <p className="eyebrow">RWANDA POLYTECHNIC</p>
        <h1 id="login-title">Welcome to your learning lab</h1>
        <p className="login-description">
          Sign in with your RP-Cloud student account to manage your learning tool sessions.
        </p>
        <form className="login-form" onSubmit={submit}>
          <label htmlFor="email">Student email</label>
          <input
            autoComplete="username"
            autoFocus
            id="email"
            name="email"
            onChange={(event) => setEmail(event.target.value)}
            placeholder="name@rp.ac.rw"
            required
            type="email"
            value={email}
          />
          <label htmlFor="password">Password</label>
          <input
            autoComplete="current-password"
            id="password"
            name="password"
            onChange={(event) => setPassword(event.target.value)}
            placeholder="Enter your password"
            required
            type="password"
            value={password}
          />
          {error && <p className="alert alert-error" role="alert">{error}</p>}
          <button className="primary-button login-submit" disabled={isLoading} type="submit">
            {isLoading ? <><span className="spinner" aria-hidden="true" /> Signing in…</> : 'Sign in'}
          </button>
        </form>
        <p className="security-note">
          Your credentials are used only for this session and are not saved on this device.
        </p>
      </section>
      <footer className="login-footer">RP-Cloud Labs · Rwanda Polytechnic</footer>
    </main>
  );
}

function Dashboard({ profile, tools, sessions, toolsError, sessionsError, onNavigate, onRefresh }) {
  const approvedCount = sessions.filter((session) =>
    String(session.status).toUpperCase() === 'APPROVED').length;
  const activeCount = sessions.filter((session) =>
    String(session.status).toUpperCase() === 'ACTIVE').length;
  const pendingCount = sessions.filter((session) =>
    String(session.status).toUpperCase() === 'REQUESTED').length;
  const rejectedCount = sessions.filter((session) =>
    String(session.status).toUpperCase() === 'REJECTED').length;
  const recentSessions = sessions.slice(0, 5);
  const name = displayValue(profile.full_name, 'student').split(' ')[0];

  return (
    <>
      <PageHeading
        eyebrow="STUDENT OVERVIEW"
        title={`Welcome back, ${name}`}
        description="Here’s an overview of your learning tools and recent session activity."
        action={<button className="secondary-button" onClick={onRefresh} type="button">Refresh data</button>}
      />
      <div className="stats-grid">
        <StatCard
          caption={toolsError ? 'Could not load tools' : 'Currently available'}
          icon="T"
          label="Available tools"
          tone="blue"
          value={toolsError ? '—' : tools.length}
        />
        <StatCard
          caption={`${activeCount} active`}
          icon="✓"
          label="Approved sessions"
          tone="green"
          value={sessionsError ? '—' : approvedCount}
        />
        <StatCard
          caption={sessionsError ? 'Could not load requests' : `${rejectedCount} rejected`}
          icon="…"
          label="Pending requests"
          tone="yellow"
          value={sessionsError ? '—' : pendingCount}
        />
      </div>

      {(toolsError || sessionsError) && (
        <div className="alert alert-error data-alert" role="alert">
          {toolsError && <p>Learning tools: {toolsError}</p>}
          {sessionsError && <p>Sessions: {sessionsError}</p>}
        </div>
      )}

      <section className="panel recent-panel">
        <div className="panel-heading">
          <div>
            <h2>Recent sessions</h2>
            <p>Your latest requests and their current status.</p>
          </div>
          <button className="text-button" onClick={() => onNavigate('sessions')} type="button">
            View all sessions <span aria-hidden="true">→</span>
          </button>
        </div>
        {recentSessions.length === 0 ? (
          <EmptyState
            action={<button className="text-button" onClick={() => onNavigate('tools')} type="button">Browse learning tools →</button>}
            description="When you request a learning tool, it will appear here."
            title="No sessions yet"
          />
        ) : (
          <SessionTable profile={profile} sessions={recentSessions} />
        )}
      </section>
    </>
  );
}

function ToolCard({ tool, onRequest }) {
  const available = tool.is_available !== false;
  return (
    <article className="tool-card">
      <div className="tool-card-top">
        <div className="tool-mark" aria-hidden="true">{displayValue(tool.category, 'LAB').slice(0, 3).toUpperCase()}</div>
        <StatusBadge status={available ? 'AVAILABLE' : 'UNAVAILABLE'} />
      </div>
      <p className="tool-category">{displayValue(tool.category, 'Learning tool')}</p>
      <h2>{displayValue(tool.tool_name, 'Unnamed tool')}</h2>
      <p className="tool-description">{displayValue(tool.description, 'No description provided.')}</p>
      <button
        className="secondary-button tool-request-button"
        disabled={!available}
        onClick={() => onRequest(tool)}
        type="button"
      >
        {available ? 'Request session' : 'Currently unavailable'} <span aria-hidden="true">→</span>
      </button>
    </article>
  );
}

function ToolsPage({ tools, isLoading, error, onRequest, onRefresh }) {
  return (
    <>
      <PageHeading
        eyebrow="RP-CLOUD CATALOG"
        title="Learning tools"
        description="Explore the tools available to your college and request a session when you’re ready."
        action={<button className="secondary-button" onClick={onRefresh} type="button">Refresh catalog</button>}
      />
      {isLoading ? (
        <div className="loading-state"><span className="spinner" aria-hidden="true" /> Loading available tools…</div>
      ) : error ? (
        <div className="alert alert-error" role="alert">
          <p>{error}</p>
          <button className="text-button" onClick={onRefresh} type="button">Try again</button>
        </div>
      ) : tools.length === 0 ? (
        <EmptyState
          description="There are no available tools in the catalog right now. Please check back later."
          title="No tools available"
        />
      ) : (
        <div className="tools-grid">
          {tools.map((tool) => (
            <ToolCard key={tool.tool_id} onRequest={onRequest} tool={tool} />
          ))}
        </div>
      )}
      <p className="data-note">Tool availability is provided by the service. College license counts are not currently exposed by the API.</p>
    </>
  );
}

function RequestPage({ tools, selectedTool, onSelectTool, isLoading, toolsError, onRefresh, onSubmit, requestState }) {
  const [toolId, setToolId] = useState(selectedTool ? String(selectedTool.tool_id) : '');
  const chosenTool = tools.find((tool) => String(tool.tool_id) === toolId);

  useEffect(() => {
    if (selectedTool) setToolId(String(selectedTool.tool_id));
  }, [selectedTool]);

  function submit(event) {
    event.preventDefault();
    if (chosenTool) onSubmit(chosenTool);
  }

  return (
    <>
      <PageHeading
        eyebrow="NEW REQUEST"
        title="Request a session"
        description="Choose a learning tool. The service will validate your account and check license availability."
      />
      <div className="request-layout">
        <form className="panel request-panel" onSubmit={submit}>
          <div className="form-section-title">
            <span className="step-number">1</span>
            <div><h2>Select a learning tool</h2><p>Choose from tools currently available to students.</p></div>
          </div>
          {isLoading ? (
            <div className="loading-state"><span className="spinner" aria-hidden="true" /> Loading tools…</div>
          ) : toolsError ? (
            <div className="alert alert-error" role="alert">
              <p>{toolsError}</p>
              <button className="text-button" onClick={onRefresh} type="button">Try again</button>
            </div>
          ) : tools.length === 0 ? (
            <EmptyState description="There are no available tools to request right now." title="Catalog is empty" />
          ) : (
            <>
              <label className="field-label" htmlFor="tool-select">Learning tool</label>
              <select
                id="tool-select"
                onChange={(event) => {
                  setToolId(event.target.value);
                  onSelectTool(tools.find((tool) => String(tool.tool_id) === event.target.value) || null);
                }}
                required
                value={toolId}
              >
                <option disabled value="">Select a tool</option>
                {tools.map((tool) => (
                  <option disabled={tool.is_available === false} key={tool.tool_id} value={tool.tool_id}>
                    {tool.tool_name}{tool.is_available === false ? ' — unavailable' : ''}
                  </option>
                ))}
              </select>
              {chosenTool && (
                <div className="selected-tool">
                  <div className="tool-mark" aria-hidden="true">{displayValue(chosenTool.category, 'LAB').slice(0, 3).toUpperCase()}</div>
                  <div>
                    <p className="tool-category">{displayValue(chosenTool.category, 'Learning tool')}</p>
                    <h3>{chosenTool.tool_name}</h3>
                    <p>{displayValue(chosenTool.description, 'No description provided.')}</p>
                  </div>
                </div>
              )}
              {requestState.error && <div className="alert alert-error" role="alert">{requestState.error}</div>}
              {requestState.success && (
                <div className="alert alert-success" role="status">
                  <strong>Request submitted</strong>
                  <span>{requestState.success.message} The current status is pending.</span>
                </div>
              )}
              <button
                className="primary-button request-submit"
                disabled={!chosenTool || requestState.isSubmitting}
                type="submit"
              >
                {requestState.isSubmitting ? <><span className="spinner" aria-hidden="true" /> Sending request…</> : 'Submit session request'}
              </button>
            </>
          )}
        </form>
        <aside className="request-aside">
          <div className="info-card">
            <span className="info-icon" aria-hidden="true">i</span>
            <h2>What happens next?</h2>
            <p>The Tool-Session Service checks your account and your college’s available license capacity.</p>
            <p>Your request appears in My Sessions with the status returned by the service.</p>
          </div>
          <div className="info-card muted-info">
            <h2>Need help?</h2>
            <p>If your account is not validated, contact your college administrator before requesting a session.</p>
          </div>
        </aside>
      </div>
    </>
  );
}

function SessionTable({ profile, sessions }) {
  return (
    <div className="table-scroll">
      <table className="session-table">
        <thead>
          <tr>
            <th scope="col">Session</th>
            <th scope="col">Learning tool</th>
            <th scope="col">College</th>
            <th scope="col">Start time</th>
            <th scope="col">Status</th>
          </tr>
        </thead>
        <tbody>
          {sessions.map((session) => (
            <tr key={session.session_id}>
              <td className="session-id">#{session.session_id}</td>
              <td>{displayValue(session.tool_name)}</td>
              <td>{displayValue(profile.college_name)}</td>
              <td>{formatDate(session.start_time)}</td>
              <td><StatusBadge status={session.status} /></td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function SessionsPage({ profile, sessions, isLoading, error, onRefresh }) {
  const [filter, setFilter] = useState('ALL');
  const filteredSessions = filter === 'ALL'
    ? sessions
    : sessions.filter((session) => String(session.status).toUpperCase() === filter);

  return (
    <>
      <PageHeading
        eyebrow="SESSION HISTORY"
        title="My sessions"
        description="Review your pending requests and learning tool session history."
        action={<button className="secondary-button" onClick={onRefresh} type="button">Refresh sessions</button>}
      />
      <section className="panel">
        <div className="session-toolbar">
          <div>
            <h2>All requests</h2>
            <p>{sessions.length} {sessions.length === 1 ? 'session' : 'sessions'} in your history</p>
          </div>
          <label className="filter-control">
            <span className="visually-hidden">Filter sessions</span>
            <select onChange={(event) => setFilter(event.target.value)} value={filter}>
              <option value="ALL">All statuses</option>
              <option value="REQUESTED">Pending</option>
              <option value="APPROVED">Approved</option>
              <option value="ACTIVE">Active</option>
              <option value="REJECTED">Rejected</option>
              <option value="COMPLETED">Completed</option>
              <option value="ENDED">Ended</option>
            </select>
          </label>
        </div>
        {isLoading ? (
          <div className="loading-state"><span className="spinner" aria-hidden="true" /> Loading your sessions…</div>
        ) : error ? (
          <div className="alert alert-error" role="alert">
            <p>{error}</p><button className="text-button" onClick={onRefresh} type="button">Try again</button>
          </div>
        ) : filteredSessions.length === 0 ? (
          <EmptyState
            description={sessions.length === 0 ? 'Your requests will appear here once you request a tool session.' : 'No sessions match this status filter.'}
            title={sessions.length === 0 ? 'No sessions yet' : 'No matching sessions'}
          />
        ) : <SessionTable profile={profile} sessions={filteredSessions} />}
      </section>
    </>
  );
}

function ProfilePage({ profile }) {
  const fields = [
    ['Full name', profile.full_name],
    ['Student ID', profile.student_id],
    ['Email address', profile.email],
    ['College', profile.college_name],
    ['College code', profile.college_code],
    ['Account status', profile.account_status],
    ['Role', profile.role],
  ];

  return (
    <>
      <PageHeading
        eyebrow="ACCOUNT INFORMATION"
        title="My profile"
        description="Your identity and account validation details are managed by your institution."
      />
      <section className="panel profile-panel">
        <div className="profile-summary">
          <div className="avatar" aria-hidden="true">
            {displayValue(profile.full_name, 'S').split(/\s+/).slice(0, 2).map((part) => part[0]).join('').toUpperCase()}
          </div>
          <div>
            <h2>{displayValue(profile.full_name)}</h2>
            <p>{displayValue(profile.email)}</p>
          </div>
          <StatusBadge status={profile.account_status} />
        </div>
        <dl className="profile-details">
          {fields.map(([label, value]) => (
            <div key={label}>
              <dt>{label}</dt>
              <dd>{label === 'Account status' ? <StatusBadge status={value} /> : displayValue(value)}</dd>
            </div>
          ))}
        </dl>
        <p className="profile-note">Protected profile details are read-only. Contact your college administrator if any information is incorrect.</p>
      </section>
    </>
  );
}

export default function App() {
  const [credentials, setCredentials] = useState(null);
  const [profile, setProfile] = useState(null);
  const [loginLoading, setLoginLoading] = useState(false);
  const [loginError, setLoginError] = useState('');
  const [page, setPage] = useState(getInitialPage);
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [tools, setTools] = useState([]);
  const [sessions, setSessions] = useState([]);
  const [toolsLoading, setToolsLoading] = useState(false);
  const [sessionsLoading, setSessionsLoading] = useState(false);
  const [toolsError, setToolsError] = useState('');
  const [sessionsError, setSessionsError] = useState('');
  const [refreshKey, setRefreshKey] = useState(0);
  const [selectedTool, setSelectedTool] = useState(null);
  const [requestState, setRequestState] = useState({ isSubmitting: false, error: '', success: null });
  const requestInFlight = useRef(false);

  useEffect(() => {
    function syncPage() {
      const requestedPage = window.location.hash.slice(1);
      setPage(validPages.includes(requestedPage) ? requestedPage : 'dashboard');
    }
    window.addEventListener('hashchange', syncPage);
    return () => window.removeEventListener('hashchange', syncPage);
  }, []);

  useEffect(() => {
    if (!credentials) return undefined;
    let active = true;
    setToolsLoading(true);
    setSessionsLoading(true);
    setToolsError('');
    setSessionsError('');

    Promise.allSettled([getTools(credentials), getSessions(credentials)])
      .then(([toolsResult, sessionsResult]) => {
        if (!active) return;
        if (toolsResult.status === 'fulfilled') setTools(toolsResult.value);
        else setToolsError(toolsResult.reason.message);
        if (sessionsResult.status === 'fulfilled') setSessions(sessionsResult.value);
        else setSessionsError(sessionsResult.reason.message);
      })
      .finally(() => {
        if (active) {
          setToolsLoading(false);
          setSessionsLoading(false);
        }
      });

    return () => { active = false; };
  }, [credentials, refreshKey]);

  async function signIn(email, password) {
    setLoginLoading(true);
    setLoginError('');
    try {
      const nextCredentials = { username: email, password };
      const student = await getProfile(nextCredentials);
      setProfile(student);
      setCredentials(nextCredentials);
      setPage('dashboard');
      window.location.hash = 'dashboard';
    } catch (error) {
      setLoginError(error instanceof ApiError ? error.message : 'Unable to connect to RP-Cloud Labs. Check the API and try again.');
    } finally {
      setLoginLoading(false);
    }
  }

  function logout() {
    setCredentials(null);
    setProfile(null);
    setTools([]);
    setSessions([]);
    setToolsError('');
    setSessionsError('');
    setSelectedTool(null);
    setRequestState({ isSubmitting: false, error: '', success: null });
    setPage('dashboard');
    window.location.hash = '';
  }

  function navigate(nextPage) {
    if (!validPages.includes(nextPage)) return;
    setPage(nextPage);
    setMobileNavOpen(false);
    if (window.location.hash !== `#${nextPage}`) window.location.hash = nextPage;
  }

  function startRequest(tool = null) {
    setSelectedTool(tool);
    setRequestState({ isSubmitting: false, error: '', success: null });
    navigate('request');
  }

  async function submitSessionRequest(tool) {
    if (requestInFlight.current) return;
    requestInFlight.current = true;
    setRequestState({ isSubmitting: true, error: '', success: null });
    try {
      const result = await createSession(credentials, tool.tool_name);
      setRequestState({ isSubmitting: false, error: '', success: { ...result, tool: tool.tool_name } });
      setRefreshKey((key) => key + 1);
    } catch (error) {
      setRequestState({
        isSubmitting: false,
        error: error instanceof ApiError ? error.message : 'Unable to submit your request. Please try again.',
        success: null,
      });
    } finally {
      requestInFlight.current = false;
    }
  }

  function refreshData() {
    setRefreshKey((key) => key + 1);
  }

  if (!credentials || !profile) {
    return <LoginPage error={loginError} isLoading={loginLoading} onLogin={signIn} />;
  }

  const currentNavigation = navigation.find((item) => item.id === page) || navigation[0];
  const userInitials = displayValue(profile.full_name, 'Student')
    .split(/\s+/).slice(0, 2).map((part) => part[0]).join('').toUpperCase();

  return (
    <div className="app-shell">
      <aside className={`sidebar ${mobileNavOpen ? 'sidebar-open' : ''}`}>
        <a className="brand sidebar-brand" href="#dashboard" onClick={() => navigate('dashboard')}>
          <span className="brand-mark">R</span>
          <span>RP-Cloud <strong>Labs</strong></span>
        </a>
        <span className="student-label">Student portal</span>
      </header>

      <section className="content">
        <p className="eyebrow">LEARNING TOOLS</p>
        {requestResult ? (
          <section className="card confirmation" aria-labelledby="confirmation-title">
            <div className="success-icon" aria-hidden="true">✓</div>
            <h1 id="confirmation-title">Request received</h1>
            <p className="intro">Your tool session request has been submitted.</p>
            <dl className="details">
              <div><dt>Learning tool</dt><dd>{requestResult.tool}</dd></div>
              <div><dt>Request status</dt><dd><span className="status">{requestResult.status}</span></dd></div>
            </dl>
            <p className="response-message" role="status">{requestResult.message}</p>
            <button className="primary-button" type="button" onClick={returnToDashboard}>
              Return to dashboard
            </button>
          </section>
        ) : (
          <>
            <h1>Request a tool session</h1>
            <p className="intro">Choose a learning tool to get started with your coursework.</p>
            <form className="card request-form" onSubmit={submitRequest}>
main
              <label htmlFor="tool">Learning tool</label>
              <select id="tool" name="tool" onChange={updateForm} required value={form.tool}>
                <option disabled value="">Select a learning tool</option>
                <option>MATLAB</option>
                <option>AutoCAD</option>
                <option>Visual Studio</option>
                <option>ArchiCAD</option>
              </select>

      {mobileNavOpen && <button aria-label="Close navigation" className="sidebar-overlay" onClick={() => setMobileNavOpen(false)} type="button" />}

      <div className="main-shell">
        <header className="topbar">
          <button
            aria-expanded={mobileNavOpen}
            aria-label={mobileNavOpen ? 'Close menu' : 'Open menu'}
            className="menu-toggle"
            onClick={() => setMobileNavOpen((open) => !open)}
            type="button"
          >
            <span /><span /><span />
          </button>
          <div className="breadcrumb"><span>RP-Cloud Labs</span><span aria-hidden="true">/</span><strong>{currentNavigation.label}</strong></div>
          <div className="topbar-user">
            <div className="topbar-user-copy">
              <strong>{displayValue(profile.full_name)}</strong>
              <span>{displayValue(profile.college_name)}</span>
            </div>
            <button aria-label="Open profile" className="avatar avatar-small" onClick={() => navigate('profile')} type="button">
              {userInitials}
            </button>
          </div>
        </header>

        <main className="page-content">
          {page === 'dashboard' && (
            <Dashboard
              onNavigate={navigate}
              onRefresh={refreshData}
              profile={profile}
              sessions={sessions}
              sessionsError={sessionsError}
              tools={tools}
              toolsError={toolsError}
            />
          )}
          {page === 'tools' && (
            <ToolsPage
              error={toolsError}
              isLoading={toolsLoading}
              onRefresh={refreshData}
              onRequest={startRequest}
              tools={tools}
            />
          )}
          {page === 'request' && (
            <RequestPage
              isLoading={toolsLoading}
              onRefresh={refreshData}
              onSelectTool={setSelectedTool}
              onSubmit={submitSessionRequest}
              requestState={requestState}
              selectedTool={selectedTool}
              tools={tools}
              toolsError={toolsError}
            />
          )}
          {page === 'sessions' && (
            <SessionsPage
              error={sessionsError}
              isLoading={sessionsLoading}
              onRefresh={refreshData}
              profile={profile}
              sessions={sessions}
            />
          )}
          {page === 'profile' && <ProfilePage profile={profile} />}
        </main>
        <footer className="app-footer">
          <span>RP-Cloud Labs · Rwanda Polytechnic</span>
          <span>Learning tools, ready when you are.</span>
        </footer>
      </div>
    </div>
  );
}
