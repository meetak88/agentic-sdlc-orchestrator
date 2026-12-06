package org.sdlcagents.core.engine;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeAction.node_async;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphDefinition;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.state.AgentState;
import org.sdlcagents.core.context.StageInsertRequest;
import org.sdlcagents.core.context.WorkflowContext;
import org.sdlcagents.core.graph.GraphException;
import org.sdlcagents.core.graph.StageDefinition;
import org.sdlcagents.core.graph.StageGraph;

/**
 * Stateful, non-linear orchestration engine for one run, executed as a LangGraph4j
 * hub-and-spoke graph: a {@code supervisor} node decides after every step what may
 * run next (from the dependency graph, gates, approvals, kill switch) and routes
 * over conditional edges to a stage node, to {@code fork_join} when several stages
 * are ready together (parallel paths that synchronise before the supervisor runs
 * again), or to {@code finish}. Every stage node routes back to the supervisor.
 * <p>
 * The context is persisted after every stage; a later {@link #run()} with the same
 * run id resumes, reusing every stage whose fingerprint has not changed.
 */
public final class WorkflowEngine {

    static final String SUPERVISOR = "supervisor";
    static final String FORK_JOIN = "fork_join";
    static final String FINISH = "finish";
    private static final String ROUTE = "route";
    private static final String WAVE = "wave";

    private final StageGraph graph;
    private final WorkflowContext ctx;
    private final Map<String, StageDefinition> optionalStages;
    private final WorkflowStateStore store;
    private final KillSwitch killSwitch;
    private final EngineSettings settings;
    private final RunLedger ledger = new RunLedger();
    private final StageExecutor executor;
    private final RollbackCoordinator rollbacks;
    private final FeedbackLoop feedback;
    private final List<StageInsertRequest> inserted = new ArrayList<>();

    public WorkflowEngine(StageGraph graph, WorkflowContext ctx, Map<String, StageDefinition> optionalStages,
                          WorkflowStateStore store, KillSwitch killSwitch, EngineSettings settings) {
        this.graph = graph;
        this.ctx = ctx;
        this.optionalStages = new LinkedHashMap<>(optionalStages);
        this.store = store;
        this.killSwitch = killSwitch;
        this.settings = settings;
        this.executor = new StageExecutor(graph, ctx, ledger, settings);
        this.rollbacks = new RollbackCoordinator(graph, ctx, ledger, settings.rollbackAnchor());
        this.feedback = new FeedbackLoop(graph, ctx, ledger);
        graph.validate();
    }

    public RunStatus run() {
        boolean resumed = loadState();
        ledger.initPending(graph.names());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("scenario", ctx.scenario());
        data.put("graph", graph.edges());
        ctx.services().audit().record(resumed ? "run_resumed" : "run_started", null, data);

        ExecutorService pool = Executors.newFixedThreadPool(settings.maxWorkers(), agentThreads(ctx.runId()));
        try {
            CompiledGraph<AgentState> compiled = buildGraph(pool).compile();
            RunnableConfig config = RunnableConfig.builder()
                    .threadId(ctx.runId())
                    .recursionLimit(settings.recursionLimit())
                    .build();
            compiled.invoke(Map.of(), config);
        } catch (GraphStateException | RuntimeException e) {
            ctx.services().audit().record("engine_error", null,
                    Map.of("error", e.getClass().getSimpleName() + ": " + e.getMessage()));
            safeStop("engine error: " + e.getMessage(), false);
            rollbacks.performIfRequested();
        } finally {
            pool.shutdownNow();
        }
        return finish();
    }

    /** Live status of every stage (for the REST API and the summary). */
    public Map<String, StageStatus> statuses() {
        return ledger.statuses();
    }

    public String stopReason() {
        return ledger.stopReason();
    }

    public String toMermaid() {
        Map<String, String> labels = new LinkedHashMap<>();
        for (Map.Entry<String, StageStatus> e : ledger.statuses().entrySet()) {
            labels.put(e.getKey(), e.getValue().name());
        }
        return graph.toMermaid(labels);
    }

    // --------------------------------------------------------- LangGraph4j graph

    private StateGraph<AgentState> buildGraph(ExecutorService pool) throws GraphStateException {
        StateGraph<AgentState> g = new StateGraph<>(data -> new AgentState(data));
        g.addNode(SUPERVISOR, node_async(state -> supervise()));
        Map<String, String> routes = new LinkedHashMap<>();
        Set<String> stageNodes = new LinkedHashSet<>(graph.names());
        stageNodes.addAll(optionalStages.keySet());
        for (String name : stageNodes) {
            if (name.equals(SUPERVISOR) || name.equals(FORK_JOIN) || name.equals(FINISH)) {
                throw new GraphException("stage name is reserved by the engine: " + name);
            }
            g.addNode(name, node_async(state -> {
                runStage(name);
                return Map.of();
            }));
            g.addEdge(name, SUPERVISOR);
            routes.put(name, name);
        }
        g.addNode(FORK_JOIN, node_async(state -> {
            List<String> wave = state.<List<String>>value(WAVE).orElse(List.of());
            runWave(wave, pool);
            return Map.of();
        }));
        g.addEdge(FORK_JOIN, SUPERVISOR);
        g.addNode(FINISH, node_async(state -> {
            rollbacks.performIfRequested();
            return Map.of();
        }));
        g.addEdge(FINISH, GraphDefinition.END);
        routes.put(FORK_JOIN, FORK_JOIN);
        routes.put(FINISH, FINISH);
        g.addEdge(GraphDefinition.START, SUPERVISOR);
        g.addConditionalEdges(SUPERVISOR, edge_async(state -> state.<String>value(ROUTE).orElse(FINISH)), routes);
        return g;
    }

    /** The hub: checks the kill switch, finds ready stages, and picks the route. */
    private Map<String, Object> supervise() {
        if (killSwitch.isHalted(ctx.runId())) {
            safeStop("kill switch: " + killSwitch.reason(ctx.runId()), true);
        }
        Map<String, Object> update = new LinkedHashMap<>();
        if (ledger.stopped()) {
            update.put(ROUTE, FINISH);
            return update;
        }
        List<String> ready = ready();
        if (ready.isEmpty()) {
            update.put(ROUTE, FINISH);
            return update;
        }
        for (String name : ready) {
            ledger.setStatus(name, StageStatus.RUNNING);
        }
        if (ready.size() == 1) {
            update.put(ROUTE, ready.get(0));
        } else {
            update.put(ROUTE, FORK_JOIN);
            ctx.services().audit().record("fork", null, Map.of("stages", ready));
        }
        update.put(WAVE, new ArrayList<>(ready));
        return update;
    }

    private List<String> ready() {
        List<String> ready = new ArrayList<>();
        for (String name : graph.topoOrder()) {
            if (ledger.status(name) != StageStatus.PENDING) {
                continue;
            }
            boolean depsDone = true;
            for (String d : graph.depsOf(name)) {
                if (!ledger.status(d).isDone()) {
                    depsDone = false;
                    break;
                }
            }
            if (depsDone) {
                ready.add(name);
            }
        }
        return ready;
    }

    // ---------------------------------------------------------------- stages

    private void runStage(String name) {
        StageStatus status = executeGuarded(name);
        ledger.setStatus(name, status);
        afterStage(name, status);
        persist(RunStatus.RUNNING);
    }

    /** Parallel branch: run all ready stages together, wait for all of them (join), then react. */
    private void runWave(List<String> wave, ExecutorService pool) {
        Map<String, Future<StageStatus>> futures = new LinkedHashMap<>();
        for (String name : wave) {
            futures.put(name, pool.submit(() -> executeGuarded(name)));
        }
        Map<String, StageStatus> results = new LinkedHashMap<>();
        for (Map.Entry<String, Future<StageStatus>> e : futures.entrySet()) {
            StageStatus status;
            try {
                status = e.getValue().get();
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                status = StageStatus.FAILED;
            } catch (Exception ex) {
                status = StageStatus.FAILED;
            }
            results.put(e.getKey(), status);
        }
        ctx.services().audit().record("join", null, Map.of("stages", new ArrayList<>(results.keySet())));
        for (Map.Entry<String, StageStatus> e : results.entrySet()) {
            ledger.setStatus(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, StageStatus> e : results.entrySet()) {
            afterStage(e.getKey(), e.getValue());
        }
        persist(RunStatus.RUNNING);
    }

    private StageStatus executeGuarded(String name) {
        try {
            return executor.execute(graph.stage(name));
        } catch (RuntimeException e) {
            ctx.services().audit().record("engine_error", name,
                    Map.of("error", e.getClass().getSimpleName() + ": " + e.getMessage()));
            ledger.record(name, new StageRecord(StageStatus.FAILED, null, null, 0, "engine error: " + e.getMessage(), 0.0));
            return StageStatus.FAILED;
        }
    }

    private void afterStage(String name, StageStatus status) {
        StageDefinition stage = graph.stage(name);
        if (status == StageStatus.FAILED) {
            String error = errorOf(name);
            boolean looped = false;
            if (stage.feedbackTarget() != null) {
                looped = feedback.tryLoop(stage, error);
                if (!looped) {
                    rollbacks.request(name, "feedback loop to " + stage.feedbackTarget() + " exhausted: " + error);
                }
            } else if (stage.rollbackOnFailure()) {
                rollbacks.request(name, error);
            }
            if (!looped) {
                safeStop("stage '" + name + "' failed: " + error, false);
            }
        } else if (status == StageStatus.BLOCKED) {
            safeStop("stage '" + name + "' blocked: " + errorOf(name), false);
        } else if (status == StageStatus.AWAITING_APPROVAL) {
            safeStop("stage '" + name + "' awaiting human approval", false);
        }
        for (StageInsertRequest ins : ctx.takePendingInserts()) {
            try {
                insert(ins, false);
            } catch (GraphException e) {
                ctx.services().audit().record("replan_rejected", ins.name(), Map.of("error", e.getMessage()));
                safeStop("invalid re-plan: " + e.getMessage(), false);
            }
        }
    }

    private String errorOf(String name) {
        StageRecord r = ledger.current(name);
        if (r == null || r.error() == null) {
            return "";
        }
        return r.error();
    }

    private void insert(StageInsertRequest ins, boolean replay) {
        StageDefinition template = optionalStages.get(ins.name());
        if (template == null) {
            throw new GraphException("unknown optional stage " + ins.name());
        }
        if (graph.contains(ins.name())) {
            return;
        }
        graph.insert(template, ins.after(), ins.before());
        ledger.setStatus(ins.name(), StageStatus.PENDING);
        inserted.add(ins);
        if (!replay) {
            ctx.services().metrics().replan();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("inserted", ins.name());
            data.put("after", ins.after());
            data.put("before", ins.before());
            data.put("reason", ins.reason());
            ctx.services().audit().record("graph_replanned", ins.name(), data);
        }
    }

    private void safeStop(String reason, boolean byKillSwitch) {
        if (ledger.stop(reason, byKillSwitch)) {
            ctx.services().audit().record("safe_stop", null, Map.of("reason", reason));
        }
    }

    // ------------------------------------------------------------ persistence

    private boolean loadState() {
        var saved = store.load(ctx.runId());
        if (saved.isEmpty()) {
            return false;
        }
        WorkflowSnapshot s = saved.get();
        ledger.loadPrior(s.stages());
        ledger.loadRuns(s.stageRuns());
        ctx.restoreOutputs(s.outputs());
        ctx.restoreDecisions(s.decisions());
        ctx.restoreFeedback(s.feedback());
        Map<String, String> fresh = ctx.answers();
        ctx.putAnswers(s.answers());
        ctx.putAnswers(fresh);
        for (StageInsertRequest ins : s.insertedStages()) {
            insert(ins, true);
        }
        return true;
    }

    private void persist(RunStatus status) {
        store.save(new WorkflowSnapshot(ctx.runId(), ctx.scenario(), status, ledger.stopReason(), graph.edges(),
                ledger.merged(), ctx.outputs(), ctx.decisions(), List.copyOf(inserted), ctx.answers(),
                ctx.feedback(), ledger.runs(), Instant.now().toString()));
    }

    private RunStatus finish() {
        Map<String, StageStatus> statuses = ledger.statuses();
        boolean allDone = true;
        boolean anyFailed = false;
        boolean anyAwaiting = false;
        for (StageStatus s : statuses.values()) {
            if (!s.isDone()) {
                allDone = false;
            }
            if (s == StageStatus.FAILED) {
                anyFailed = true;
            }
            if (s == StageStatus.AWAITING_APPROVAL) {
                anyAwaiting = true;
            }
        }
        RunStatus status;
        if (allDone) {
            status = RunStatus.COMPLETED;
        } else if (anyFailed) {
            status = RunStatus.FAILED;
        } else if (ledger.halted()) {
            status = RunStatus.HALTED;
        } else if (anyAwaiting) {
            status = RunStatus.AWAITING_APPROVAL;
        } else {
            status = RunStatus.SAFE_STOPPED;
        }
        ctx.services().metrics().finished(status.name());
        persist(status);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", status.name());
        data.put("stop_reason", ledger.stopReason());
        data.put("stages", statuses);
        data.put("metrics", ctx.services().metrics().summary());
        ctx.services().audit().record("run_finished", null, data);
        return status;
    }

    private static java.util.concurrent.ThreadFactory agentThreads(String runId) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, "agent-" + runId + "-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }
}
