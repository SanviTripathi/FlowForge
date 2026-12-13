import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import type { TaskDefinition, Workflow } from '../../types/workflow';
import {
  addTaskToWorkflow,
  connectTasks,
  insertTaskOnEdge,
  removeTaskFromWorkflow,
  updateTaskInWorkflow,
} from '../graphMutations';
import { validateDag } from '../dag';
import { computeDagLayout } from '../layout';

function makeTask(id: string, type: TaskDefinition['type'] = 'transform', x = 0, y = 0): TaskDefinition {
  return {
    id,
    name: `Task ${id}`,
    type,
    description: '',
    status: 'PENDING',
    config: {},
    position: { x, y },
  };
}

function makeBaseWorkflow(): Workflow {
  return {
    id: 'wf-test',
    name: 'Test Pipeline',
    description: '',
    version: 'v1',
    updatedAt: new Date().toISOString(),
    tasks: [
      makeTask('extract', 'extract', 80, 160),
      makeTask('validate', 'validate', 400, 160),
      makeTask('load', 'load', 720, 160),
    ],
    dependencies: [
      { id: 'dep-extract-validate', source: 'extract', target: 'validate' },
      { id: 'dep-validate-load', source: 'validate', target: 'load' },
    ],
  };
}

describe('Graph mutations and DAG acceptance criteria', () => {
  it('1. Inserts a task into a single edge (Extract -> Validate -> Transform -> Load)', () => {
    const wf = makeBaseWorkflow();
    const res = insertTaskOnEdge(wf, 'validate', 'load', makeTask('transform', 'transform'));
    assert.equal(res.error, undefined);
    const next = res.workflow!;

    const deps = next.dependencies.map((d) => `${d.source}->${d.target}`);
    assert.ok(!deps.includes('validate->load'), 'direct edge must be removed');
    assert.ok(deps.includes('extract->validate'));
    assert.ok(deps.includes('validate->transform'));
    assert.ok(deps.includes('transform->load'));

    const dag = validateDag(
      next.tasks.map((t) => t.id),
      next.dependencies
    );
    assert.equal(dag.isValid, true);
    assert.deepEqual(dag.topologicalOrder, ['extract', 'validate', 'transform', 'load']);
  });

  it('2 & 5. Inserts a task into one branch of a branching DAG while preserving unrelated branches', () => {
    const wf: Workflow = {
      id: 'wf-branch',
      name: 'Branching',
      description: '',
      version: 'v1',
      updatedAt: new Date().toISOString(),
      tasks: [
        makeTask('root', 'extract'),
        makeTask('branch-a', 'transform'),
        makeTask('branch-b', 'transform'),
        makeTask('join', 'load'),
      ],
      dependencies: [
        { id: '1', source: 'root', target: 'branch-a' },
        { id: '2', source: 'root', target: 'branch-b' },
        { id: '3', source: 'branch-a', target: 'join' },
        { id: '4', source: 'branch-b', target: 'join' },
      ],
    };

    const res = insertTaskOnEdge(wf, 'root', 'branch-a', makeTask('validate-a', 'validate'));
    const next = res.workflow!;
    const deps = next.dependencies.map((d) => `${d.source}->${d.target}`);
    assert.ok(!deps.includes('root->branch-a'));
    assert.ok(deps.includes('root->validate-a'));
    assert.ok(deps.includes('validate-a->branch-a'));
    // Unrelated branch preserved untouched:
    assert.ok(deps.includes('root->branch-b'));
    assert.ok(deps.includes('branch-a->join'));
    assert.ok(deps.includes('branch-b->join'));
  });

  it('3 & 4. Inserts tasks before a join and after a join', () => {
    const wf: Workflow = {
      id: 'wf-join',
      name: 'Join',
      description: '',
      version: 'v1',
      updatedAt: new Date().toISOString(),
      tasks: [
        makeTask('a', 'extract'),
        makeTask('b', 'http'),
        makeTask('join', 'transform'),
        makeTask('out', 'load'),
      ],
      dependencies: [
        { id: '1', source: 'a', target: 'join' },
        { id: '2', source: 'b', target: 'join' },
        { id: '3', source: 'join', target: 'out' },
      ],
    };

    const beforeJoin = insertTaskOnEdge(wf, 'a', 'join', makeTask('pre-join', 'validate'));
    const afterJoin = insertTaskOnEdge(beforeJoin.workflow!, 'join', 'out', makeTask('post-join', 'transform'));
    const next = afterJoin.workflow!;

    const deps = next.dependencies.map((d) => `${d.source}->${d.target}`);
    assert.deepEqual(
      deps.sort(),
      ['a->pre-join', 'b->join', 'join->post-join', 'post-join->out', 'pre-join->join'].sort()
    );
  });

  it('6. Repeatedly inserts multiple tasks into the same path without corruption', () => {
    let wf = makeBaseWorkflow();
    wf = insertTaskOnEdge(wf, 'validate', 'load', makeTask('t1', 'transform')).workflow!;
    wf = insertTaskOnEdge(wf, 't1', 'load', makeTask('t2', 'transform')).workflow!;
    wf = insertTaskOnEdge(wf, 'validate', 't1', makeTask('t0', 'transform')).workflow!;

    const dag = validateDag(
      wf.tasks.map((t) => t.id),
      wf.dependencies
    );
    assert.equal(dag.isValid, true);
    assert.deepEqual(dag.topologicalOrder, ['extract', 'validate', 't0', 't1', 't2', 'load']);
  });

  it('9. Rejects connections that introduce a circular dependency or duplicate edge', () => {
    const wf = makeBaseWorkflow();
    const cycleRes = connectTasks(wf, 'load', 'extract');
    assert.equal(cycleRes.workflow, undefined);
    assert.ok(cycleRes.error?.includes('Circular dependency'));

    const dupRes = connectTasks(wf, 'extract', 'validate');
    assert.equal(dupRes.workflow, undefined);
    assert.ok(dupRes.error?.includes('already exists'));
  });

  it('10. Handles removal of an intermediate task with both bridge and disconnect policies', () => {
    const wf = makeBaseWorkflow();
    const bridged = removeTaskFromWorkflow(wf, 'validate', 'bridge');
    assert.deepEqual(
      bridged.workflow!.dependencies.map((d) => `${d.source}->${d.target}`),
      ['extract->load']
    );

    const disconnected = removeTaskFromWorkflow(wf, 'validate', 'disconnect');
    assert.deepEqual(disconnected.workflow!.dependencies, []);
  });

  it('Safely updates task IDs across incoming and outgoing edges', () => {
    const wf = makeBaseWorkflow();
    const updated = updateTaskInWorkflow(wf, 'validate', makeTask('validate_clean', 'validate'));
    assert.deepEqual(
      updated.workflow!.dependencies.map((d) => `${d.source}->${d.target}`),
      ['extract->validate_clean', 'validate_clean->load']
    );
  });

  it('Computes non-overlapping LR and TB topological layouts for branching/joining DAGs', () => {
    const wf: Workflow = {
      id: 'wf-layout',
      name: 'Layout',
      description: '',
      version: 'v1',
      updatedAt: new Date().toISOString(),
      tasks: [
        makeTask('root', 'extract'),
        makeTask('left', 'transform'),
        makeTask('right', 'transform'),
        makeTask('sink', 'load'),
      ],
      dependencies: [
        { id: '1', source: 'root', target: 'left' },
        { id: '2', source: 'root', target: 'right' },
        { id: '3', source: 'left', target: 'sink' },
        { id: '4', source: 'right', target: 'sink' },
      ],
    };

    const lr = computeDagLayout(wf.tasks, wf.dependencies, 'LR');
    const byIdLr = Object.fromEntries(lr.map((t) => [t.id, t.position]));
    assert.ok(byIdLr.root.x < byIdLr.left.x);
    assert.ok(byIdLr.left.x === byIdLr.right.x);
    assert.ok(byIdLr.left.y !== byIdLr.right.y);
    assert.ok(byIdLr.left.x < byIdLr.sink.x);

    const tb = computeDagLayout(wf.tasks, wf.dependencies, 'TB');
    const byIdTb = Object.fromEntries(tb.map((t) => [t.id, t.position]));
    assert.ok(byIdTb.root.y < byIdTb.left.y);
    assert.ok(byIdTb.left.y === byIdTb.right.y);
    assert.ok(byIdTb.left.x !== byIdTb.right.x);
    assert.ok(byIdTb.left.y < byIdTb.sink.y);
  });

  it('Rejects invalid or duplicate task additions atomically', () => {
    const wf = makeBaseWorkflow();
    const dup = addTaskToWorkflow(wf, makeTask('extract'));
    assert.ok(dup.error?.includes('already exists'));
    assert.equal(wf.tasks.length, 3);
  });
});
