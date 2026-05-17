import { createFileRoute, Link } from '@tanstack/react-router'
import { useQuery } from '@tanstack/react-query'
import { useMemo } from 'react'
import {
  Background,
  Controls,
  Handle,
  MiniMap,
  Position,
  ReactFlow,
  type Edge,
  type Node,
  type NodeTypes,
} from '@xyflow/react'

import '@xyflow/react/dist/style.css'

import { getClient } from '#/lib/api'
import { configIsComplete, loadConfig } from '#/lib/config'

export const Route = createFileRoute('/graph')({ component: GraphPage })

type NodeType =
  | 'TEXT'
  | 'SOURCE'
  | 'LANGUAGE'
  | 'TERM'
  | 'SHINGLE'
  | 'CONTENT_TYPE'
  | 'PROGRAMMING_LANGUAGE'

type LexicaNode = {
  id: string
  type: NodeType
  label: string
  weight?: number | null
}

type LexicaEdge = {
  source: string
  target: string
  type: string
  weight?: number | null
}

type TextGraph = { nodes: Array<LexicaNode>; edges: Array<LexicaEdge> }

const COLORS: Record<NodeType, string> = {
  TEXT: '#328f97',
  SOURCE: '#2f6a4a',
  LANGUAGE: '#7a4eaf',
  TERM: '#b08d2a',
  SHINGLE: '#a86523',
  CONTENT_TYPE: '#cc4f4f',
  PROGRAMMING_LANGUAGE: '#3b6dc4',
}

// Custom node component — small pill with a coloured dot per type.
function LexicaNodeCard({
  data,
}: {
  data: { label: string; nodeType: NodeType; weight?: number | null }
}) {
  const color = COLORS[data.nodeType]
  return (
    <div
      className="rounded-md border bg-white/90 px-2 py-1 text-xs shadow-sm"
      style={{ borderColor: color }}
    >
      <Handle type="target" position={Position.Left} style={{ background: color }} />
      <div className="flex items-center gap-1.5">
        <span
          className="inline-block h-2 w-2 rounded-full"
          style={{ background: color }}
        />
        <span className="font-medium">{truncate(data.label, 28)}</span>
        {typeof data.weight === 'number' && (
          <span className="text-[10px] text-gray-500">×{data.weight}</span>
        )}
      </div>
      <Handle type="source" position={Position.Right} style={{ background: color }} />
    </div>
  )
}

const nodeTypes: NodeTypes = { lexica: LexicaNodeCard }

function GraphPage() {
  const ready = configIsComplete(loadConfig())

  const { data, isFetching, error, refetch } = useQuery({
    queryKey: ['graph'],
    enabled: ready,
    queryFn: async () => {
      const client = getClient()
      const res = await client.GET('/texts/graph' as never, {
        params: { query: { maxTexts: 50, topTerms: 20 } },
      } as never)
      if (res.error) throw new Error(JSON.stringify(res.error))
      return res.data as TextGraph
    },
  })

  const { nodes, edges } = useMemo(() => layout(data), [data])

  if (!ready) {
    return (
      <main className="flex min-h-screen items-center justify-center text-[var(--sea-ink)]">
        <Link to="/" className="underline">
          Open Settings first
        </Link>
      </main>
    )
  }

  return (
    <main className="min-h-screen bg-[var(--foam)] p-6 text-[var(--sea-ink)]">
      <header className="mx-auto flex max-w-6xl items-center justify-between pb-4">
        <div className="flex items-center gap-4">
          <Link to="/" className="text-sm underline">
            ← Search
          </Link>
          <h1 className="text-2xl font-bold tracking-tight">Trails</h1>
        </div>
        <div className="flex items-center gap-2 text-sm">
          {isFetching && <span className="text-[var(--sea-ink-soft)]">Loading…</span>}
          <button
            className="rounded-md border border-[var(--line)] bg-white/70 px-3 py-1 text-sm hover:bg-white"
            onClick={() => refetch()}
          >
            Refresh
          </button>
        </div>
      </header>

      {error && (
        <p className="mx-auto max-w-6xl text-sm text-red-600">{String(error)}</p>
      )}

      <Legend />

      <div className="mx-auto mt-4 h-[calc(100vh-180px)] max-w-6xl overflow-hidden rounded-xl border border-[var(--line)] bg-white/80 shadow-sm">
        <ReactFlow
          nodes={nodes}
          edges={edges}
          nodeTypes={nodeTypes}
          fitView
          fitViewOptions={{ padding: 0.2 }}
          minZoom={0.2}
          maxZoom={2}
          proOptions={{ hideAttribution: true }}
        >
          <Background gap={20} />
          <Controls />
          <MiniMap pannable zoomable />
        </ReactFlow>
      </div>
    </main>
  )
}

function Legend() {
  const entries: Array<[NodeType, string]> = [
    ['TEXT', 'text'],
    ['SOURCE', 'source'],
    ['LANGUAGE', 'language'],
    ['CONTENT_TYPE', 'content type'],
    ['PROGRAMMING_LANGUAGE', 'programming language'],
    ['TERM', 'term'],
  ]
  return (
    <ul className="mx-auto flex max-w-6xl flex-wrap gap-3 text-xs text-[var(--sea-ink-soft)]">
      {entries.map(([type, label]) => (
        <li key={type} className="flex items-center gap-1.5">
          <span
            className="inline-block h-2.5 w-2.5 rounded-full"
            style={{ background: COLORS[type] }}
          />
          {label}
        </li>
      ))}
    </ul>
  )
}

function truncate(s: string, max: number) {
  return s.length <= max ? s : s.slice(0, max - 1) + '…'
}

/**
 * Bucketed layout. Different node types go in vertical columns so the graph reads
 * left → right: classifiers on the left, TEXTs in the middle, terms on the right.
 * Within each column nodes are stacked top-to-bottom. Drag to refine.
 */
function layout(data: TextGraph | undefined): {
  nodes: Array<Node>
  edges: Array<Edge>
} {
  if (!data) return { nodes: [], edges: [] }

  const columns: Record<NodeType, number> = {
    SOURCE: 0,
    LANGUAGE: 1,
    CONTENT_TYPE: 2,
    PROGRAMMING_LANGUAGE: 3,
    TEXT: 4,
    TERM: 5,
    SHINGLE: 5,
  }
  const xStep = 260
  const yStep = 60
  const counts: Record<NodeType, number> = {
    SOURCE: 0,
    LANGUAGE: 0,
    CONTENT_TYPE: 0,
    PROGRAMMING_LANGUAGE: 0,
    TEXT: 0,
    TERM: 0,
    SHINGLE: 0,
  }

  const nodes: Array<Node> = data.nodes.map((n) => {
    const col = columns[n.type] ?? 4
    const row = counts[n.type]++
    return {
      id: n.id,
      type: 'lexica',
      position: { x: col * xStep, y: row * yStep },
      data: { label: n.label, nodeType: n.type, weight: n.weight ?? null },
    }
  })

  const edges: Array<Edge> = data.edges.map((e, i) => ({
    id: `${e.source}__${e.target}__${e.type}__${i}`,
    source: e.source,
    target: e.target,
    label: e.type.replaceAll('_', ' ').toLowerCase(),
    style: { stroke: 'rgba(23,58,64,0.35)' },
    labelStyle: { fontSize: 9, fill: '#416166' },
  }))

  return { nodes, edges }
}
