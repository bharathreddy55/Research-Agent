import { useState, useEffect, useRef, useCallback } from 'react';
import './index.css';
import ReactMarkdown from 'react-markdown';
import { API_ORIGIN, sessionFetch, login, logout } from './auth';

// -----------------------------------------------------------------------------
// Interfaces
// -----------------------------------------------------------------------------
interface RunResponse {
  id: string;
  userId?: string;
  query: string;
  depth: string;
  status: string;
  budgetCapPaise: number;
  costPaise: number;
  tokensIn: number;
  tokensOut: number;
  startedAt?: string;
  finishedAt?: string;
  failureReason?: string;
}

interface StepResponse {
  id: string;
  runId: string;
  seq: number;
  agent: string;
  action: string;
  prompt?: string;
  response?: string;
  tokensIn: number;
  tokensOut: number;
  costPaise: number;
  durationMs: number;
  createdAt: string;
}

interface SourceEntity {
  id: number;
  runId: string;
  sourceNumber: number;
  url: string;
  title?: string;
  snippet?: string;
  domain?: string;
  fetchedOk: boolean;
  fetchError?: string;
  snapshotId?: string;
  contentHash?: string;
  content?: string;
  registrableDomain?: string;
  publisherGroup?: string;
  evidenceFamilyId?: string;
}

interface ClaimEntity {
  id: string;
  runId: string;
  statement: string;
  exactQuote?: string;
  sourceDomain?: string;
  assessmentStatus: 'QUOTATION_ORIGIN_ONLY' | 'LEGACY_UNASSESSED' | 'POSSIBLE_CONFLICT';
  supportingDomains?: string;
  contradictionNotes?: string;
  evidenceSnapshotId?: string;
  evidenceContentHash?: string;
  quoteStart?: number;
  quoteEnd?: number;
  quoteMatchStatus?: string;
  independenceStatus?: string;
  evidenceFamilyCount?: number;
  independenceNotes?: string;
}

function QuoteEvidenceView({ claim, sources }: { claim: ClaimEntity; sources: SourceEntity[] }) {
  if (!claim.quoteMatchStatus) return <p className="mt-2 text-xs text-text-muted">Quotation validation unavailable for this older claim.</p>;
  const source = sources.find(s => s.snapshotId === claim.evidenceSnapshotId && s.contentHash === claim.evidenceContentHash);
  const start = claim.quoteStart;
  const end = claim.quoteEnd;
  const text = source?.content;
  if (text == null || start == null || end == null || !Number.isInteger(start) || !Number.isInteger(end)
    || start < 0 || end <= start || end > text.length || text.slice(start, end) !== claim.exactQuote) {
    return <p className="mt-2 text-xs text-text-muted">Saved quotation evidence is unavailable.</p>;
  }
  return (
    <details className="mt-2 text-xs text-text-muted">
      <summary className="cursor-pointer">View quotation in saved source</summary>
      <p className="my-2">{claim.quoteMatchStatus === 'EXACT' ? 'Exact text match' : 'Whitespace differences only'}. This checks the quotation’s origin; it does not verify the claim.</p>
      <p className="whitespace-pre-wrap">{text.slice(Math.max(0, start - 160), start)}<mark>{text.slice(start, end)}</mark>{text.slice(end, Math.min(text.length, end + 160))}</p>
    </details>
  );
}

interface ReportResponse {
  id: string;
  runId: string;
  query: string;
  title: string;
  markdownContent: string;
  pdfPath?: string;
  version: number;
  evidenceAssessment: 'QUOTATION_ORIGIN_ONLY' | 'LEGACY_UNASSESSED';
  totalSources: number;
  previousDraftContent?: string;
  createdAt: string;
}

interface StreamEvent {
  runId: string;
  sequence: number;
  status: string;
  agent: string;
  message: string;
  tokensIn: number;
  tokensOut: number;
  costPaise: number;
  ts: string;
}

type StreamConnection = 'CONNECTING' | 'CONNECTED' | 'RECONNECTING' | 'OFFLINE';

const isTerminalStatus = (status?: string) =>
  status ? ['COMPLETED', 'FAILED', 'CANCELLED'].includes(status.toUpperCase()) : false;

const AGENT_ORDER = [
  'PLANNER',
  'SEARCHER',
  'READER',
  'VERIFIER',
  'WRITER',
  'REFLECTION_CRITIC',
  'CITATION_VALIDATOR',
];

const API_BASE = `${API_ORIGIN}/api/runs`;
const HISTORY_PAGE_SIZE = 20;

const mergeRuns = (newRuns: RunResponse[], existing: RunResponse[]) => {
  const seen = new Set(newRuns.map(run => run.id));
  return [...newRuns, ...existing.filter(run => !seen.has(run.id))];
};

const safeExternalUrl = (value: string): string | null => {
  try {
    const url = new URL(value);
    return ['http:', 'https:'].includes(url.protocol) && !url.username && !url.password ? url.href : null;
  } catch {
    return null;
  }
};

// Components
const MarkdownRenderer = ({ content }: { content: string }) => (
  <div className="markdown-body">
    <ReactMarkdown
      components={{
        h1: ({ children }) => <h1 className="text-2xl font-bold text-text-h mb-4">{children}</h1>,
        h2: ({ children }) => <h2 className="text-xl font-semibold text-text-h mb-3">{children}</h2>,
        h3: ({ children }) => <h3 className="text-lg font-semibold text-text-h mb-2">{children}</h3>,
        p: ({ children }) => <p className="text-text-main mb-4 leading-relaxed">{children}</p>,
        a: ({ href, children }) => (
          <a href={href} className="text-primary hover:text-primary-hover underline" target="_blank" rel="noreferrer">
            {children}
          </a>
        ),
        blockquote: ({ children }) => (
          <blockquote className="border-l-4 border-primary bg-primary/10 pl-4 pr-3 py-2 my-4 italic text-text-muted">{children}</blockquote>
        ),
        code: (props) => {
          const { children } = props;
          return <code className="bg-bg-card-hover px-2 py-1 rounded text-sm font-mono">{children}</code>;
        },
        pre: ({ children }) => <pre className="bg-bg-card-hover p-4 rounded-lg overflow-auto my-4 text-sm font-mono">{children}</pre>,
        ul: ({ children }) => <ul className="list-disc pl-6 my-4 space-y-2">{children}</ul>,
        ol: ({ children }) => <ol className="list-decimal pl-6 my-4 space-y-2">{children}</ol>,
        li: ({ children }) => <li className="text-text-main">{children}</li>,
        table: ({ children }) => <table className="w-full border-collapse my-4">{children}</table>,
        th: ({ children }) => (
          <th className="border border-border-color bg-bg-card-hover px-4 py-2 text-left text-xs font-medium text-text-muted">{children}</th>
        ),
        td: ({ children }) => <td className="border border-border-color px-4 py-2 text-xs text-text-main">{children}</td>,
      }}
      >
        {content}
      </ReactMarkdown>
  </div>
);

// API Service Functions
const runService = {
  listRuns: async (page: number = 0, size: number = HISTORY_PAGE_SIZE): Promise<RunResponse[]> => {
    const res = await sessionFetch(`${API_BASE}?page=${page}&size=${size}`);
    if (!res.ok) throw new Error('Failed to fetch runs');
    return res.json();
  },

  createRun: async (query: string, depth: string, budgetCapPaise: number) => {
    const res = await sessionFetch(API_BASE, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        query: query.trim(),
        depth,
        budgetCapPaise,
      }),
    });
    if (!res.ok) {
      const err = await res.json();
      throw new Error(err.error || err.message || 'Failed to create run');
    }
    return res.json();
  },

  getRun: async (runId: string) => {
    const res = await sessionFetch(`${API_BASE}/${runId}`);
    if (!res.ok) throw new Error(`Failed to fetch run (${res.status})`);
    return res.json();
  },

  cancelRun: async (runId: string) => {
    const res = await sessionFetch(`${API_BASE}/${runId}/cancel`, { method: 'POST' });
    if (!res.ok) throw new Error('Failed to cancel run');
  },

  getReport: async (runId: string, version: number | null = null): Promise<ReportResponse> => {
    const suffix = version == null ? '' : `?version=${version}`;
    const res = await sessionFetch(`${API_BASE}/${runId}/report${suffix}`);
    if (res.status === 404) throw new Error('Report not found');
    if (!res.ok) throw new Error('Failed to fetch report');
    return res.json();
  },
  getReportVersions: async (runId: string): Promise<number[]> => {
    const res = await sessionFetch(`${API_BASE}/${runId}/report/versions`);
    if (!res.ok) throw new Error('Failed to fetch report versions');
    return res.json();
  },

  getSteps: async (runId: string) => {
    const res = await sessionFetch(`${API_BASE}/${runId}/trace`);
    if (!res.ok) throw new Error('Failed to fetch steps');
    return res.json();
  },

  getSources: async (runId: string) => {
    const res = await sessionFetch(`${API_BASE}/${runId}/sources`);
    if (!res.ok) throw new Error('Failed to fetch sources');
    return res.json();
  },

  getClaims: async (runId: string) => {
    const res = await sessionFetch(`${API_BASE}/${runId}/claims`);
    if (!res.ok) throw new Error('Failed to fetch claims');
    return res.json();
  },
};

// SSE Hook
const useEventSource = (
  runId: string | null,
  active: boolean,
  onMessage: (data: StreamEvent) => void,
  onTerminal: (status: string) => void,
  onConnection: (state: StreamConnection) => void,
  onReconcile: (runId: string, afterGap: boolean, replayReady: boolean) => Promise<void> | void,
) => {
  const onMessageRef = useRef(onMessage);
  const onTerminalRef = useRef(onTerminal);
  const onConnectionRef = useRef(onConnection);
  const onReconcileRef = useRef(onReconcile);
  useEffect(() => {
    onMessageRef.current = onMessage;
    onTerminalRef.current = onTerminal;
    onConnectionRef.current = onConnection;
    onReconcileRef.current = onReconcile;
  });

  useEffect(() => {
    if (!runId || !active) return;
    let disposed = false;
    let eventSource: EventSource | null = null;
    let retryTimer: ReturnType<typeof setTimeout> | undefined;
    let attempts = 0;
    let hadGap = false;
    let cursor = 0;
    let replayReady = false;
    let reconciling = false;
    let reconcileAgain = false;
    const reconcile = () => {
      if (disposed) return;
      if (reconciling) { reconcileAgain = true; return; }
      reconciling = true;
      const gapForThisPass = hadGap;
      hadGap = false;
      Promise.resolve(onReconcileRef.current(runId, gapForThisPass, replayReady))
        .catch((error) => { console.warn('Run status reconciliation failed:', error); })
        .finally(() => {
          reconciling = false;
          if (hadGap || reconcileAgain) {
            reconcileAgain = false;
            reconcile();
          }
        });
    };
    const reconnectOnOnline = () => {
      if (!eventSource && !retryTimer) connect();
    };

    const eventTypes = ['PENDING', 'QUEUED', 'RUNNING', 'PLANNING', 'SEARCHING', 'READING', 'VERIFYING', 'WRITING', 'REFLECTING', 'VALIDATING_CITATIONS', 'COMPLETED', 'FAILED', 'CANCELLED'];
    const connect = () => {
      if (disposed) return;
      replayReady = false;
      onConnectionRef.current(attempts ? 'RECONNECTING' : 'CONNECTING');
      const source = new EventSource(`${API_BASE}/${encodeURIComponent(runId)}/stream?after=${cursor}`, { withCredentials: true });
      eventSource = source;
      source.onopen = () => {
        if (disposed || eventSource !== source) return;
        attempts = 0;
        onConnectionRef.current('CONNECTED');
      };
      source.onmessage = (event) => {
        if (disposed || eventSource !== source) return;
        try {
          const data = JSON.parse(event.data) as StreamEvent;
          if (Number.isSafeInteger(data.sequence) && data.sequence > cursor) {
            cursor = data.sequence;
            onMessageRef.current(data);
          }
        }
        catch (e) { console.warn('Could not parse SSE message:', e); }
      };
      eventTypes.forEach((type) => source.addEventListener(type, (event) => {
        if (disposed || eventSource !== source) return;
        try {
          const data: StreamEvent = JSON.parse((event as MessageEvent).data);
          if (Number.isSafeInteger(data.sequence) && data.sequence > cursor) {
            cursor = data.sequence;
            onMessageRef.current(data);
          }
          if (isTerminalStatus(type)) {
            onTerminalRef.current(type);
            source.close();
          }
        } catch (e) {
          console.warn('Could not parse SSE custom event:', e);
        }
      }));
      source.addEventListener('GAP', () => {
        if (disposed || eventSource !== source) return;
        hadGap = true;
        reconcile();
      });
      source.addEventListener('REPLAYED', () => {
        if (disposed || eventSource !== source) return;
        replayReady = true;
        reconcile();
      });
      source.onerror = () => {
        if (disposed || eventSource !== source) return;
        source.close();
        eventSource = null;
        replayReady = false;
        onConnectionRef.current(navigator.onLine ? 'RECONNECTING' : 'OFFLINE');
        reconcile();
        // One explicit retry policy; closing prevents EventSource's own retry loop.
        const delay = Math.min(30000, 1000 * 2 ** Math.min(attempts++, 5));
        retryTimer = setTimeout(() => { retryTimer = undefined; connect(); }, delay + Math.random() * 500);
      };
    };
    window.addEventListener('online', reconnectOnOnline);
    connect();
    // Reconcile the stored run even when the event wake-up signal is missed.
    const snapshotTimer = setInterval(reconcile, 10000);
    return () => {
      disposed = true;
      window.removeEventListener('online', reconnectOnOnline);
      clearInterval(snapshotTimer);
      if (retryTimer) clearTimeout(retryTimer);
      eventSource?.close();
    };
  }, [runId, active]);
};

export default function App() {
  const [user, setUser] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    const expired = () => { setUser(null); setError('Your session ended. Please sign in again.'); };
    window.addEventListener('session-expired', expired);
    fetch(`${API_ORIGIN}/api/auth/me`, { credentials: 'include', cache: 'no-store' }).then(async (res) => {
      if (res.ok) {
        const identity = await res.json();
        if (active) setUser(identity.username);
      } else if (res.status !== 401) {
        throw new Error('Cannot connect to the sign-in service');
      }
    }).catch(() => { if (active) setError('Cannot connect to the sign-in service.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; window.removeEventListener('session-expired', expired); };
  }, []);

  if (loading) return <main className="p-8">Loading your session…</main>;
  if (user) return <>
    <div className="flex justify-end items-center gap-4 p-3 bg-bg-card">
      <span>Signed in as {user}</span>
      <button disabled={busy} onClick={async () => {
        setBusy(true); setError('');
        try { await logout(); setUser(null); setPassword(''); }
        catch (e) { setError(e instanceof Error ? e.message : 'Sign-out failed'); }
        finally { setBusy(false); }
      }}>Sign out</button>
      {error && <span role="alert">{error}</span>}
    </div>
    <Dashboard key={user} />
  </>;

  return <main className="min-h-screen flex items-center justify-center p-6">
    <form className="bg-bg-card rounded-xl p-8 flex flex-col gap-4 w-full max-w-md" onSubmit={async (event) => {
      event.preventDefault(); setBusy(true); setError('');
      try { setUser(await login(username.trim(), password)); setPassword(''); }
      catch (e) { setError(e instanceof Error ? e.message : 'Sign-in failed'); }
      finally { setBusy(false); }
    }}>
      <h1 className="text-2xl font-bold">Sign in to ResearchAgent</h1>
      <p>Your research runs are private to your account.</p>
      <label htmlFor="username">Username</label>
      <input id="username" autoComplete="username" value={username} required
        className="p-3 border rounded text-text-main bg-bg-card-hover" onChange={event => setUsername(event.target.value)} />
      <label htmlFor="password">Password</label>
      <input id="password" type="password" autoComplete="current-password" value={password} required
        className="p-3 border rounded text-text-main bg-bg-card-hover" onChange={event => setPassword(event.target.value)} />
      {error && <p role="alert">{error}</p>}
      <button type="submit" disabled={busy} className="bg-primary rounded p-3">{busy ? 'Signing in…' : 'Sign in'}</button>
    </form>
  </main>;
}

function Dashboard() {
  // Form State
  const [query, setQuery] = useState('');
  const [depth, setDepth] = useState<'QUICK' | 'STANDARD' | 'DEEP'>('STANDARD');
  const [budgetCapPaise, setBudgetCapPaise] = useState(1500); // ₹15 default

  // Active Run State
  const [activeRunId, setActiveRunId] = useState<string | null>(null);
  const [runData, setRunData] = useState<RunResponse | null>(null);
  const [streamLogs, setStreamLogs] = useState<StreamEvent[]>([]);
  const [currentAgent, setCurrentAgent] = useState<string>('PLANNER');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [isRefreshingUsage, setIsRefreshingUsage] = useState(false);
  const [actionError, setActionError] = useState('');
  const [isStreaming, setIsStreaming] = useState(false);
  const [streamConnection, setStreamConnection] = useState<StreamConnection>('CONNECTING');
  const [streamGap, setStreamGap] = useState(false);
  const activeRunIdRef = useRef<string | null>(null);
  const seenEventsRef = useRef<Set<string>>(new Set());

  // Tabs & Views
  const [activeTab, setActiveTab] = useState<'brief' | 'traces' | 'sources' | 'claims'>('brief');
  const [report, setReport] = useState<ReportResponse | null>(null);
  const [reportVersions, setReportVersions] = useState<number[]>([]);
  const [selectedReportVersion, setSelectedReportVersion] = useState<number | null>(null);
  const [reportLoading, setReportLoading] = useState(false);
  const [reportError, setReportError] = useState('');
  const [detailError, setDetailError] = useState('');
  const selectedReportVersionRef = useRef<number | null>(null);
  const reportRequestIdRef = useRef(0);
  const [traces, setTraces] = useState<StepResponse[]>([]);
  const [sources, setSources] = useState<SourceEntity[]>([]);
  const [claims, setClaims] = useState<ClaimEntity[]>([]);
  const [pastRuns, setPastRuns] = useState<RunResponse[]>([]);
  const [nextHistoryPage, setNextHistoryPage] = useState(1);
  const [hasMoreHistory, setHasMoreHistory] = useState(false);
  const [historyBusy, setHistoryBusy] = useState(true);
  const [historyError, setHistoryError] = useState('');
  const historyRequestPending = useRef(false);
  const [showDraftDiff, setShowDraftDiff] = useState(false);

  const logEndRef = useRef<HTMLDivElement>(null);

  useEffect(() => { activeRunIdRef.current = activeRunId; }, [activeRunId]);

  const fetchRunDetails = useCallback(async (runId: string) => {
    try {
      const reportRequestId = ++reportRequestIdRef.current;
      setReportLoading(false);
      const version = selectedReportVersionRef.current;
      const [runRes, reportRes, versionsRes, traceRes, sourceRes, claimRes] = await Promise.allSettled([
        runService.getRun(runId),
        runService.getReport(runId, version),
        runService.getReportVersions(runId),
        runService.getSteps(runId),
        runService.getSources(runId),
        runService.getClaims(runId),
      ]);

      if (activeRunIdRef.current !== runId) return;

      if (runRes.status === 'fulfilled') {
        setRunData(runRes.value);
        setPastRuns(previous => previous.map(run => run.id === runId ? runRes.value : run));
        if (isTerminalStatus(runRes.value.status)) setIsStreaming(false);
      }
      setDetailError([runRes, traceRes, sourceRes, claimRes].some(result => result.status === 'rejected')
        ? 'Some run details could not be loaded. Retry to refresh the status, step traces, sources, and claims.'
        : '');
      if (reportRequestIdRef.current === reportRequestId) {
        setReport(reportRes.status === 'fulfilled' ? reportRes.value : null);
        setReportVersions(versionsRes.status === 'fulfilled' ? versionsRes.value : []);
        setReportError(reportRes.status === 'rejected' && runRes.status === 'fulfilled' && runRes.value.status === 'COMPLETED'
          && !(reportRes.reason instanceof Error && reportRes.reason.message === 'Report not found'
            && versionsRes.status === 'fulfilled' && versionsRes.value.length === 0)
          ? 'Could not load the saved report. Try selecting this run again.'
          : versionsRes.status === 'rejected' && reportRes.status === 'fulfilled'
            ? 'Could not load the saved version list.' : '');
      }
      if (traceRes.status === 'fulfilled') setTraces(traceRes.value);
      if (sourceRes.status === 'fulfilled') setSources(sourceRes.value);
      if (claimRes.status === 'fulfilled') setClaims(claimRes.value);
    } catch (e) {
      console.warn('Error fetching run details:', e);
      if (activeRunIdRef.current === runId) setDetailError('Run details could not be loaded. Retry to refresh them.');
    }
  }, []);

  // Load past runs on startup
  useEffect(() => {
    let active = true;
    runService.listRuns(0).then(data => {
      if (!active) return;
      setPastRuns(data);
      setHasMoreHistory(data.length === HISTORY_PAGE_SIZE);
      setHistoryError('');
      const unfinished = data.find(run => !isTerminalStatus(run.status));
      if (unfinished && activeRunIdRef.current === null) {
        activeRunIdRef.current = unfinished.id;
        setActiveRunId(unfinished.id);
        setRunData(unfinished);
        setIsStreaming(true);
        void fetchRunDetails(unfinished.id);
      }
    }).catch(() => {
      if (active) setHistoryError('Could not load run history. Try again.');
    }).finally(() => {
      if (active) setHistoryBusy(false);
    });
    return () => { active = false; };
  }, [fetchRunDetails]);

  // Auto-scroll logs
  useEffect(() => {
    logEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [streamLogs]);

  const isTerminal = isTerminalStatus;

  // SSE Hook
  useEventSource(
    activeRunId,
    isStreaming,
    (data) => {
      const key = `${data.runId}:${data.sequence}`;
      if (seenEventsRef.current.has(key)) return;
      seenEventsRef.current.add(key);
      if (seenEventsRef.current.size > 500) seenEventsRef.current.clear();
      setStreamLogs((prev) => [...prev.slice(-199), data]);
      if (data.agent) setCurrentAgent(data.agent);

      if (isTerminal(data.status)) {
        setIsStreaming(false);
        if (activeRunId) {
          fetchRunDetails(activeRunId);
          fetchPastRuns();
        }
      }
    },
    () => {
      setIsStreaming(false);
      if (activeRunId) {
        fetchRunDetails(activeRunId);
        fetchPastRuns();
      }
    },
    setStreamConnection,
    async (runId, afterGap, replayReady) => {
      if (afterGap) setStreamGap(true);
      try {
        const run = await runService.getRun(runId) as RunResponse;
        if (activeRunIdRef.current !== runId) return;
        setRunData(run);
        setPastRuns(previous => previous.map(item => item.id === runId ? run : item));
        if (isTerminal(run.status) && replayReady) {
          setIsStreaming(false);
          await fetchRunDetails(runId);
          await fetchPastRuns();
        } else if (afterGap) {
          const savedSteps = await runService.getSteps(runId) as StepResponse[];
          if (activeRunIdRef.current === runId) setTraces(savedSteps);
        }
      } catch (e) {
        if (activeRunIdRef.current === runId && e instanceof Error && /\((403|404)\)$/.test(e.message)) {
          setIsStreaming(false);
          setStreamConnection('OFFLINE');
          setActiveRunId(null);
          setRunData(null);
          void fetchPastRuns();
          return;
        }
        throw e;
      }
    },
  );

  async function fetchPastRuns() {
    try {
      const data = await runService.listRuns(0);
      setPastRuns(previous => mergeRuns(data, previous));
      if (nextHistoryPage === 1) setHasMoreHistory(data.length === HISTORY_PAGE_SIZE);
      setHistoryError('');
    } catch {
      setHistoryError('Could not load run history. Try again.');
    } finally {
      setHistoryBusy(false);
    }
  }

  async function loadMoreHistory() {
    if (historyRequestPending.current || !hasMoreHistory) return;
    historyRequestPending.current = true;
    setHistoryBusy(true);
    setHistoryError('');
    try {
      const data = await runService.listRuns(nextHistoryPage);
      setPastRuns(previous => mergeRuns(previous, data));
      setNextHistoryPage(page => page + 1);
      setHasMoreHistory(data.length === HISTORY_PAGE_SIZE);
    } catch {
      setHistoryError('Could not load older runs. Try again.');
    } finally {
      historyRequestPending.current = false;
      setHistoryBusy(false);
    }
  }

  async function chooseReportVersion(version: number | null) {
    const runId = activeRunIdRef.current;
    if (!runId || reportLoading) return;
    const requestId = ++reportRequestIdRef.current;
    setReportLoading(true);
    setReportError('');
    try {
      const saved = await runService.getReport(runId, version);
      if (activeRunIdRef.current !== runId || reportRequestIdRef.current !== requestId) return;
      selectedReportVersionRef.current = version;
      setSelectedReportVersion(version);
      setReport(saved);
      setShowDraftDiff(false);
    } catch {
      if (activeRunIdRef.current === runId && reportRequestIdRef.current === requestId) {
        setReportError('Could not load that saved version. Try again.');
      }
    } finally {
      if (activeRunIdRef.current === runId && reportRequestIdRef.current === requestId) setReportLoading(false);
    }
  }

  const handleSubmitRun = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!query.trim() || isSubmitting) return;

    setIsSubmitting(true);
    setActionError('');

    try {
      const run = await runService.createRun(query.trim(), depth, budgetCapPaise);
      setStreamLogs([]);
      seenEventsRef.current.clear();
      setStreamGap(false);
      setStreamConnection('CONNECTING');
      setReport(null);
      setReportVersions([]);
      setReportError('');
      setDetailError('');
      setReportLoading(false);
      selectedReportVersionRef.current = null;
      setSelectedReportVersion(null);
      reportRequestIdRef.current++;
      setShowDraftDiff(false);
      setTraces([]);
      setSources([]);
      setClaims([]);
      activeRunIdRef.current = run.id;
      setActiveRunId(run.id);
      setRunData(run);
      setIsStreaming(true);
      await fetchPastRuns();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'Could not start research.');
    } finally {
      setIsSubmitting(false);
    }
  };

  const handleCancelRun = async () => {
    if (!activeRunId) return;
    setActionError('');
    try {
      await runService.cancelRun(activeRunId);
      setIsStreaming(false);
      await fetchRunDetails(activeRunId);
      await fetchPastRuns();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : 'Could not cancel research.');
    }
  };

  const refreshCancelledUsage = async () => {
    const runId = activeRunIdRef.current;
    if (!runId || isRefreshingUsage) return;
    setIsRefreshingUsage(true);
    try {
      await fetchRunDetails(runId);
    } finally {
      setIsRefreshingUsage(false);
    }
  };

  const selectPastRun = (runId: string) => {
    setActionError('');
    activeRunIdRef.current = runId;
    setActiveRunId(runId);
    setStreamLogs([]);
    seenEventsRef.current.clear();
    setStreamGap(false);
    setStreamConnection('CONNECTING');
    const past = pastRuns.find((r) => r.id === runId);
    setRunData(past ?? null);
    setReport(null);
    setReportVersions([]);
    setReportError('');
    setDetailError('');
    setReportLoading(false);
    selectedReportVersionRef.current = null;
    setSelectedReportVersion(null);
    reportRequestIdRef.current++;
    setTraces([]);
    setSources([]);
    setClaims([]);
    setShowDraftDiff(false);
    if (past && !isTerminal(past.status)) {
      setIsStreaming(true);
    } else {
      setIsStreaming(false);
    }
    fetchRunDetails(runId);
  };

  return (
    <div className="app-container min-h-screen flex flex-col">
      {/* Top Navbar */}
      <header className="navbar flex items-center px-4 sm:px-6 py-4 bg-bg-card border border-border-color rounded-xl mb-6">
        <div className="nav-brand flex items-center gap-3">
          <span className="brand-logo text-2xl">⚡</span>
          <div>
            <h1 className="brand-title text-xl font-bold text-text-h">ResearchAgent</h1>
            <p className="brand-subtitle text-sm text-text-muted">Your Autonomous AI Research Team, On Demand</p>
          </div>
        </div>
      </header>

      {actionError && <p role="alert" className="mb-4 rounded-lg border border-accent-red p-3 text-accent-red">{actionError}</p>}

      {/* Main Layout Grid */}
      <main className="main-layout flex-1 flex flex-col lg:flex-row gap-6">
        {/* Left Column: Form & History */}
        <aside className="sidebar w-full lg:w-72 lg:shrink-0">
          {/* Launch Form Card */}
          <div className="card bg-bg-card border border-border-color rounded-xl p-6 mb-6">
            <h2 className="card-title text-lg font-semibold text-text-h mb-4">New Research Task</h2>
            <form onSubmit={handleSubmitRun} className="space-y-4">
              <div className="form-group">
                <label htmlFor="research-query" className="form-label block text-sm font-medium text-text-muted mb-2">Research Query</label>
                <textarea
                  id="research-query"
                  className="form-textarea w-full px-4 py-3 bg-bg-primary border border-border-color rounded-lg text-text-main font-mono resize-y focus:outline-none focus:border-primary"
                  rows={3}
                  placeholder="e.g. Compare quantum key distribution vs post-quantum lattice cryptography in 2026..."
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  required
                />
              </div>

              <fieldset className="form-group">
                <legend className="form-label block text-sm font-medium text-text-muted mb-2">Depth Level</legend>
                <div className="depth-selector grid grid-cols-3 gap-2">
                  {(['QUICK', 'STANDARD', 'DEEP'] as const).map((d) => (
                    <button
                      key={d}
                      type="button"
                      aria-pressed={depth === d}
                      className={`depth-btn w-full px-3 py-2 bg-bg-primary border border-border-color rounded-lg text-text-sm font-medium text-text-muted cursor-pointer flex flex-col items-center transition-all duration-200 ${depth === d ? 'border-primary bg-primary/10 text-primary' : ''}`}
                      onClick={() => setDepth(d)}
                    >
                      {d}
                      <span className="depth-sub mt-1 text-xs font-normal opacity-80">
                        {d === 'QUICK' ? '~2 min' : d === 'STANDARD' ? '~5 min' : '~10 min'}
                      </span>
                    </button>
                  ))}
                </div>
              </fieldset>

              <div className="form-group">
                <label htmlFor="budget-cap" className="form-label block text-sm font-medium text-text-muted mb-2">
                  Budget Cap: <strong className="font-medium">₹{(budgetCapPaise / 100).toFixed(2)}</strong> ({budgetCapPaise} paise)
                </label>
                <input
                  id="budget-cap"
                  type="range"
                  min={500}
                  max={5000}
                  step={100}
                  value={budgetCapPaise}
                  onChange={(e) => setBudgetCapPaise(Number(e.target.value))}
                  className="form-range w-full accent-primary"
                />
              </div>

              <button
                type="submit"
                className="submit-btn w-full px-6 py-3 bg-primary text-white font-medium rounded-lg transition-colors duration-200 hover:bg-primary-hover disabled:opacity-60 disabled:cursor-not-allowed"
                disabled={isSubmitting || !query.trim()}
              >
                {isSubmitting ? 'Launching Agents...' : '🚀 Start AI Research Team'}
              </button>
            </form>
          </div>

          {/* Past Runs History List */}
          <div className="card history-card bg-bg-card border border-border-color rounded-xl p-6 mb-6">
            <h3 className="card-title text-lg font-semibold text-text-h mb-4">Past Runs</h3>
            <div className="history-list flex flex-col gap-2 max-h-[320px] overflow-y-auto">
              {pastRuns.length === 0 && historyBusy ? (
                <p role="status" className="empty-msg text-center text-text-muted py-4">Loading run history…</p>
              ) : pastRuns.length === 0 && !historyError ? (
                <p className="empty-msg text-center text-text-muted py-4">No prior runs recorded yet.</p>
              ) : (
                pastRuns.map((r) => (
                  <button
                    type="button"
                    key={r.id}
                    className={`history-item w-full text-left px-4 py-3 bg-bg-primary border border-border-color rounded-lg cursor-pointer transition-colors duration-200 ${activeRunId === r.id ? 'border-primary' : ''}`}
                    onClick={() => selectPastRun(r.id)}
                    aria-current={activeRunId === r.id ? 'true' : undefined}
                  >
                    <div className="history-item-header flex justify-between items-start mb-2">
                      <span className={`status-badge px-2 py-1 rounded text-xs font-medium ${r.status.toLowerCase() === 'completed' ? 'bg-accent-green/20 text-accent-green' : r.status.toLowerCase() === 'failed' ? 'bg-accent-red/20 text-accent-red' : 'bg-primary/20 text-primary'}`}>
                        {r.status}
                      </span>
                      <span className="history-cost text-xs text-text-muted">₹{(r.costPaise / 100).toFixed(2)}</span>
                    </div>
                    <div className="history-query text-sm text-text-main truncate">{r.query}</div>
                  </button>
                ))
              )}
            </div>
            {historyError && <p role="alert" className="mt-3 text-sm text-accent-red">{historyError}</p>}
            {pastRuns.length === 0 && historyError && (
              <button type="button" className="mt-3 w-full rounded-lg border border-border-color px-4 py-2 text-sm hover:bg-bg-card-hover" onClick={() => void fetchPastRuns()} disabled={historyBusy}>
                Retry history
              </button>
            )}
            {hasMoreHistory && pastRuns.length > 0 && (
              <button type="button" className="mt-3 w-full rounded-lg border border-border-color px-4 py-2 text-sm hover:bg-bg-card-hover disabled:opacity-60" onClick={() => void loadMoreHistory()} disabled={historyBusy}>
                {historyBusy ? 'Loading older runs…' : 'Load older runs'}
              </button>
            )}
          </div>
        </aside>

        {/* Right Column: Execution Pipeline, Real-time Stream & Report Tabs */}
        <section className="content-area min-w-0 flex-1 flex flex-col gap-6">
          {/* Agent Pipeline Progress Bar */}
          {activeRunId && (
            <div className="card pipeline-card bg-bg-card border border-border-color rounded-xl p-6">
              <div className="pipeline-header flex flex-wrap items-start justify-between gap-3 mb-4">
                <div>
                  <h2 className="run-headline text-lg font-semibold text-text-h">{runData?.query || 'Executing Research Task'}</h2>
                  <span className="run-id-tag text-xs text-text-muted">ID: {activeRunId}</span>
                  {runData && <p role="status" className="mt-2 text-sm text-text-muted">Status: {runData.status}</p>}
                </div>
                {isStreaming && (
                  <button
                    className="cancel-btn px-4 py-2 bg-accent-red/10 border border-accent-red text-accent-red rounded-lg font-medium hover:bg-accent-red/20 transition-colors duration-200"
                    onClick={handleCancelRun}
                  >
                    Cancel research
                  </button>
                )}
              </div>

              {runData?.status === 'CANCELLED' && (
                <div className="mb-4 text-sm text-text-muted">
                  <p role="status">Cancellation requested. A call already in progress may finish and incur a charge. Final usage may update after that call returns.</p>
                  <p className="mt-2">Recorded usage: {runData.tokensIn} tokens in, {runData.tokensOut} tokens out, ₹{(runData.costPaise / 100).toFixed(2)}.</p>
                  <button type="button" className="mt-2 rounded-lg border border-border-color px-3 py-1.5 hover:bg-bg-card-hover disabled:opacity-60"
                    onClick={() => void refreshCancelledUsage()} disabled={isRefreshingUsage}>
                    {isRefreshingUsage ? 'Refreshing usage…' : 'Refresh final usage'}
                  </button>
                </div>
              )}
              {runData?.status === 'FAILED' && (
                <p role="alert" className="mb-4 rounded-lg border border-accent-red p-3 text-sm text-accent-red">
                  {runData.failureReason || 'Research stopped before a report could be saved.'}
                </p>
              )}
              {detailError && (
                <div role="alert" className="mb-4 rounded-lg border border-accent-amber p-3 text-sm text-text-main">
                  <p>{detailError}</p>
                  <button type="button" className="mt-2 rounded-lg border border-border-color px-3 py-1.5 hover:bg-bg-card-hover"
                    onClick={() => { if (activeRunId) void fetchRunDetails(activeRunId); }}>
                    Retry details
                  </button>
                </div>
              )}

              {/* Step Pipeline Visualization */}
              <div className="overflow-x-auto">
              <div className="pipeline-steps min-w-[620px] flex items-center justify-between relative">
                <div className="absolute inset-0 h-0.5 bg-border-color"></div>
                {AGENT_ORDER.map((agentName, idx) => {
                  const isCurrent = currentAgent === agentName && isStreaming;
                  const currentIdx = AGENT_ORDER.indexOf(currentAgent);
                  const isDone = currentIdx > idx || runData?.status === 'COMPLETED';

                  return (
                    <div
                      key={agentName}
                      className={`pipeline-node flex flex-col items-center relative z-10 ${isCurrent ? 'current' : ''} ${isDone ? 'done' : ''}`}
                    >
                      <div className={`node-icon w-8 h-8 flex items-center justify-center rounded-full bg-bg-primary border border-border-color text-text-sm font-medium text-text-muted ${isDone ? 'bg-accent-green border-accent-green text-white' : ''} ${isCurrent ? 'bg-primary border-primary text-white shadow-[0_0_12px_var(--primary)]' : ''}`}>
                        {isDone ? '✓' : idx + 1}
                      </div>
                      <span className="node-label mt-2 text-xs font-medium text-text-muted">{agentName.replace('_', ' ')}</span>
                    </div>
                  );
                })}
              </div>
              </div>
            </div>
          )}

          {/* Live Agent Stream Console */}
          {isStreaming && (
            <div className="card console-card bg-[#050b14] border border-border-color rounded-xl p-6">
              <div className="console-header flex items-center justify-between mb-3">
                <h3 className="text-lg font-semibold text-text-h">⚡ Real-time Agent Thought Stream</h3>
                <span role="status" className="live-indicator text-xs font-semibold bg-accent-green/20 text-accent-green px-3 py-1 rounded">{streamConnection === 'CONNECTED' ? 'LIVE' : streamConnection === 'CONNECTING' ? 'CONNECTING' : streamConnection === 'OFFLINE' ? 'OFFLINE — retrying' : 'RECONNECTING'}</span>
              </div>
              {streamGap && <p role="status" className="text-xs text-text-muted mb-3">Some saved progress messages could not be replayed. The run status and saved step trace are refreshed from the server.</p>}
              <div className="console-logs font-mono text-sm flex flex-col gap-1.5 max-h-[220px] overflow-y-auto">
                {streamLogs.map((log, index) => (
                  <div key={index} className="log-line flex items-start">
                    <span className="log-ts text-xs text-muted-400 mr-2">[{log.ts ? log.ts.split('T')[1].slice(0, 8) : 'LOG'}]</span>
                    <span className="log-agent text-xs font-medium text-blue-400 mr-2">[{log.agent || 'SYSTEM'}]</span>
                    <span className="log-msg flex-1 text-text-muted">{log.message}</span>
                  </div>
                ))}
                <div ref={logEndRef} className="h-0.5" />
              </div>
            </div>
          )}

          {/* Results Tab View */}
          {runData && (
            <div className="card results-card bg-bg-card border border-border-color rounded-xl p-6">
              {/* Tab Navigation */}
              <div className="tab-nav flex overflow-x-auto border-b border-border-color pb-4 mb-6">
                <button
                  className={`tab-btn px-4 py-2 text-sm font-medium text-text-muted hover:bg-bg-card-hover hover:text-primary rounded-lg transition-colors duration-200 ${activeTab === 'brief' ? 'bg-bg-card-hover text-primary' : ''}`}
                  aria-pressed={activeTab === 'brief'}
                  onClick={() => setActiveTab('brief')}
                >
                  📄 Research Brief
                </button>
                <button
                  className={`tab-btn px-4 py-2 text-sm font-medium text-text-muted hover:bg-bg-card-hover hover:text-primary rounded-lg transition-colors duration-200 ${activeTab === 'traces' ? 'bg-bg-card-hover text-primary' : ''}`}
                  aria-pressed={activeTab === 'traces'}
                  onClick={() => setActiveTab('traces')}
                >
                  🔍 Step Traces ({traces.length})
                </button>
                <button
                  className={`tab-btn px-4 py-2 text-sm font-medium text-text-muted hover:bg-bg-card-hover hover:text-primary rounded-lg transition-colors duration-200 ${activeTab === 'sources' ? 'bg-bg-card-hover text-primary' : ''}`}
                  aria-pressed={activeTab === 'sources'}
                  onClick={() => setActiveTab('sources')}
                >
                  🌐 Sources ({sources.length})
                </button>
                <button
                  className={`tab-btn px-4 py-2 text-sm font-medium text-text-muted hover:bg-bg-card-hover hover:text-primary rounded-lg transition-colors duration-200 ${activeTab === 'claims' ? 'bg-bg-card-hover text-primary' : ''}`}
                  aria-pressed={activeTab === 'claims'}
                  onClick={() => setActiveTab('claims')}
                >
                  ⚖️ Claims & Evidence ({claims.length})
                </button>
              </div>

              {/* Tab 1: Brief & PDF Export */}
              {activeTab === 'brief' && (
                <div className="tab-content">
                  {report ? (
                    <div className="space-y-6">
                      <div className="report-toolbar flex flex-wrap items-center justify-between gap-3">
                        <div className="px-4 py-2 bg-sky-500/10 text-text-main text-sm rounded-lg">
                          {report.evidenceAssessment === 'QUOTATION_ORIGIN_ONLY'
                            ? 'Quotation origin checked. Claim support and source independence are unassessed.'
                            : 'Legacy report: evidence checks are unavailable.'}
                        </div>

                        {reportVersions.length > 1 && (
                          <div className="flex items-center gap-2">
                            <label htmlFor="report-version" className="text-sm text-text-muted">Saved version</label>
                            <select id="report-version" className="rounded-lg border border-border-color bg-bg-primary px-3 py-2 text-sm text-text-main"
                              value={selectedReportVersion ?? 'latest'} disabled={reportLoading}
                              onChange={event => void chooseReportVersion(event.target.value === 'latest' ? null : Number(event.target.value))}>
                              <option value="latest">Latest (v{reportVersions[0]})</option>
                              {reportVersions.slice(1).map(version => <option key={version} value={version}>Version {version}</option>)}
                            </select>
                          </div>
                        )}

                        {report.previousDraftContent && (
                          <button
                            className="toggle-diff-btn px-4 py-2 text-sm font-medium bg-bg-primary border border-border-color rounded-lg hover:bg-bg-card-hover transition-colors duration-200"
                            onClick={() => setShowDraftDiff(!showDraftDiff)}
                          >
                            {showDraftDiff ? `Show version ${report.version}` : 'View preceding saved revision text'}
                          </button>
                        )}

                        <a
                          href={`${API_BASE}/${activeRunId}/pdf?version=${report.version}`}
                          target="_blank"
                          rel="noreferrer"
                          className="pdf-dl-btn px-5 py-2 bg-primary text-white font-medium rounded-lg hover:bg-primary-hover transition-colors duration-200"
                        >
                          📥 Download v{report.version} PDF
                        </a>
                      </div>

                      {reportLoading && <p role="status" className="text-sm text-text-muted">Loading saved version…</p>}
                      {reportError && <p role="alert" className="text-sm text-accent-red">{reportError}</p>}

                      {showDraftDiff && report.previousDraftContent ? (
                        <div className="draft-diff-container bg-bg-primary border border-border-color rounded-lg p-4">
                          <h3 className="text-lg font-semibold text-text-h mb-3">Revision preceding version {report.version}</h3>
                          <pre className="markdown-pre w-full bg-bg-card-hover p-3 rounded text-sm font-mono text-text-main overflow-auto">{report.previousDraftContent}</pre>
                        </div>
                      ) : (
                        <div className="markdown-body">
                          <h1 className="text-2xl font-bold text-text-h mb-4">{report.title}</h1>
                          <MarkdownRenderer content={report.markdownContent} />
                        </div>
                      )}
                    </div>
                  ) : (
                    <p role={reportError ? 'alert' : 'status'} className="empty-msg text-center text-text-muted py-8">
                      {reportError || (runData.status === 'FAILED'
                        ? 'Research failed before a report could be saved. Check the run status and step trace.'
                        : runData.status === 'CANCELLED'
                          ? 'Research was cancelled before a report could be saved.'
                          : runData.status === 'COMPLETED'
                            ? 'This completed run has no saved report.'
                            : runData.status === 'PENDING' || runData.status === 'QUEUED'
                              ? 'Research is queued. The report will appear when processing finishes.'
                              : 'Research is in progress. The report will appear when it is saved.')}
                    </p>
                  )}
                </div>
              )}

              {/* Tab 2: Step Traces Audit */}
              {activeTab === 'traces' && (
                <div className="tab-content overflow-x-auto">
                  <table className="data-table w-full border-collapse">
                    <thead>
                      <tr className="bg-bg-card-hover">
                        <th className="px-4 py-3 text-left text-xs font-medium text-text-muted">Seq</th>
                        <th className="px-4 py-3 text-left text-xs font-medium text-text-muted">Agent</th>
                        <th className="px-4 py-3 text-left text-xs font-medium text-text-muted">Action</th>
                        <th className="px-4 py-3 text-left text-xs font-medium text-text-muted">Tokens In/Out</th>
                        <th className="px-4 py-3 text-left text-xs font-medium text-text-muted">Cost</th>
                        <th className="px-4 py-3 text-left text-xs font-medium text-text-muted">Duration</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-border-color">
                      {traces.map((t) => (
                        <tr key={t.id || t.seq} className="hover:bg-bg-primary">
                          <td className="px-4 py-3 text-xs font-medium text-text-main">{t.seq}</td>
                          <td className="px-4 py-3 text-xs font-medium text-primary">{t.agent}</td>
                          <td className="px-4 py-3 text-xs font-medium text-text-main">{t.action}</td>
                          <td className="px-4 py-3 text-xs font-medium text-text-main">{t.tokensIn} / {t.tokensOut}</td>
                          <td className="px-4 py-3 text-xs font-medium text-text-main">₹{(t.costPaise / 100).toFixed(2)}</td>
                          <td className="px-4 py-3 text-xs font-medium text-text-main">{t.durationMs}ms</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}

              {/* Tab 3: Sources */}
              {activeTab === 'sources' && (
                <div className="tab-content">
                  <div className="sources-grid grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
                    {sources.map((s) => (
                      <div key={s.id} className="source-card bg-bg-primary border border-border-color rounded-lg p-4">
                        <div className="source-header flex items-center justify-between mb-2">
                          <span className="source-num text-xs font-medium bg-bg-primary/50 px-2 py-1 rounded">[{s.sourceNumber}]</span>
                          <span className="source-domain text-xs font-medium text-text-muted">{s.domain}</span>
                        </div>
                        {safeExternalUrl(s.url) ? (
                          <a href={safeExternalUrl(s.url)!} target="_blank" rel="noopener noreferrer" className="source-title block break-words text-sm font-medium text-primary hover:text-primary-hover mb-2">
                            {s.title || s.url}
                          </a>
                        ) : (
                          <span className="source-title block break-words text-sm text-text-muted mb-2">{s.title || 'Source link unavailable'}</span>
                        )}
                        <p className="source-snippet text-xs text-text-muted">{s.snippet}</p>
                        {s.evidenceFamilyId && <p className="mt-2 text-xs text-text-muted">
                          Site: {s.registrableDomain ?? 'unknown'}{s.publisherGroup ? ` · Publisher group: ${s.publisherGroup}` : ''}<br />
                          Evidence group: {s.evidenceFamilyId}
                        </p>}
                      </div>
                    ))}
                  </div>
                </div>
              )}

              {/* Tab 4: Candidate claims and saved evidence */}
              {activeTab === 'claims' && (
                <div className="tab-content">
                  <div className="claims-list flex flex-col gap-3">
                    {claims.map((c) => (
                      <div key={c.id} className={`claim-card p-4 bg-bg-primary rounded-lg border-l-4 ${c.assessmentStatus === 'POSSIBLE_CONFLICT' ? 'border-accent-red' : 'border-accent-amber'}`}>
                        <div className="claim-header flex items-start gap-3 mb-2">
                          <span className={`claim-badge px-2 py-1 text-xs font-medium rounded ${c.assessmentStatus === 'POSSIBLE_CONFLICT' ? 'bg-accent-red/20 text-accent-red' : 'bg-accent-amber/20 text-accent-amber'}`}>
                            {c.assessmentStatus === 'POSSIBLE_CONFLICT' ? 'Possible conflict' : c.assessmentStatus === 'QUOTATION_ORIGIN_ONLY' ? 'Quotation check recorded' : 'Legacy claim'}
                          </span>
                          {c.sourceDomain && <span className="claim-domain text-xs font-medium text-text-muted">Domain: {c.sourceDomain}</span>}
                        </div>
                        <p className="claim-statement text-xs font-medium text-text-main">Candidate interpretation: {c.statement}</p>
                        {c.exactQuote && (
                          <blockquote className="claim-quote mt-2 pl-4 border-l-2 border-accent-amber italic text-xs text-text-muted">
                            "{c.exactQuote}"
                          </blockquote>
                        )}
                        {c.supportingDomains && (
                          <div className="supporting-domains mt-2 text-xs font-medium text-text-muted">
                            Candidate source hosts: <strong className="font-medium">{c.supportingDomains}</strong>
                          </div>
                        )}
                        <QuoteEvidenceView claim={c} sources={sources} />
                        <p className="mt-2 text-xs text-text-muted">A matching quotation identifies source text; it does not prove this interpretation or the source's reliability.</p>
                        <p className="mt-2 text-xs text-text-muted">
                          {c.independenceStatus ? `Evidence groups: ${c.evidenceFamilyCount ?? 0}. ${c.independenceNotes ?? 'Independence unconfirmed.'}` : 'Source independence has not been assessed for this older claim.'}
                        </p>
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>
          )}
        </section>
      </main>
    </div>
  );
}
