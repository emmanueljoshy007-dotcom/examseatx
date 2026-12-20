import { useState, useEffect, useCallback } from 'react'
import {
  Monitor,
  Clock,
  Calendar,
  MapPin,
  Users,
  Search,
  Maximize2,
  Minimize2,
  ArrowLeft,
  RefreshCw,
  Printer,
  Table2,
  LayoutGrid,
} from 'lucide-react'
import { Link } from 'react-router-dom'
import { examsApi } from '../api/exams'

/**
 * Parse a register number so cohort years & lateral prefixes sort cleanly
 * (e.g., VJC19CS067 -> VJC22CS012 -> VJC23CS003 -> LVJC23CS190).
 */
function parseRegSortKey(roll) {
  const s = (roll || '').trim().toUpperCase()
  const cohortMatch = s.match(/^(L?)([A-Z]+)(\d{2})([A-Z]+)(\d+)$/)
  if (cohortMatch) {
    return {
      isCohort: true,
      lateral: cohortMatch[1] ? 1 : 0,
      college: cohortMatch[2],
      year: parseInt(cohortMatch[3], 10),
      branch: cohortMatch[4],
      num: parseInt(cohortMatch[5], 10),
      raw: s,
    }
  }
  return { isCohort: false, raw: s }
}

function compareRegisterNumbers(a, b) {
  const ka = parseRegSortKey(a)
  const kb = parseRegSortKey(b)
  if (ka.isCohort && kb.isCohort) {
    if (ka.year !== kb.year) return ka.year - kb.year
    if (ka.lateral !== kb.lateral) return ka.lateral - kb.lateral
    if (ka.college !== kb.college) return ka.college.localeCompare(kb.college)
    if (ka.branch !== kb.branch) return ka.branch.localeCompare(kb.branch)
    if (ka.num !== kb.num) return ka.num - kb.num
  }
  return ka.raw.localeCompare(kb.raw, undefined, { numeric: true, sensitivity: 'base' })
}

/**
 * Compress consecutive register numbers (run >= 3 becomes START - END; length 2 stays A, B).
 * Matches official university seating arrangement sheet formatting.
 */
function formatRegisterRanges(rolls) {
  if (!rolls || rolls.length === 0) return '—'
  const sorted = [...new Set(rolls.map((r) => (r || '').trim().toUpperCase()).filter(Boolean))].sort(
    compareRegisterNumbers
  )

  const splitTrailingDigits = (val) => {
    const m = val.match(/^(.*?)(\d+)$/)
    if (!m) return null
    return { prefix: m[1], digits: m[2], num: parseInt(m[2], 10), width: m[2].length, raw: val }
  }

  const parts = []
  let i = 0
  while (i < sorted.length) {
    const startItem = splitTrailingDigits(sorted[i])
    if (!startItem) {
      parts.push(sorted[i])
      i++
      continue
    }

    let j = i
    while (j + 1 < sorted.length) {
      const curr = splitTrailingDigits(sorted[j])
      const next = splitTrailingDigits(sorted[j + 1])
      if (
        curr &&
        next &&
        curr.prefix === next.prefix &&
        curr.width === next.width &&
        next.num === curr.num + 1
      ) {
        j++
      } else {
        break
      }
    }

    const runLen = j - i + 1
    if (runLen >= 3) {
      parts.push(`${sorted[i]} - ${sorted[j]}`)
    } else if (runLen === 2) {
      parts.push(sorted[i], sorted[j])
    } else {
      parts.push(sorted[i])
    }
    i = j + 1
  }

  return parts.join(', ')
}

function formatDateDMY(dateStr) {
  if (!dateStr) return '—'
  const parts = String(dateStr).split('-')
  if (parts.length === 3) return `${parts[2]}-${parts[1]}-${parts[0]}`
  return String(dateStr)
}

function getSessionLabel(startTime) {
  if (!startTime) return 'FN'
  const hour = parseInt(String(startTime).split(':')[0], 10)
  if (!Number.isNaN(hour) && hour >= 12) return 'AN'
  return 'FN'
}

/**
 * DigitalNoticeBoardPage - Module 9: User Feedback & Display Module
 *
 * Renders the official "MAIN SEATING ARRANGEMENT" (Class Room | Branch | Register Number)
 * table with compressed consecutive register number ranges, print support, quick search,
 * and optional Hall Cards view.
 */
export default function DigitalNoticeBoardPage() {
  const [currentTime, setCurrentTime] = useState(new Date())
  const [exams, setExams] = useState([])
  const [selectedExamId, setSelectedExamId] = useState('')
  const [hallArrangements, setHallArrangements] = useState([])
  const [searchQuery, setSearchQuery] = useState('')
  const [displayMode, setDisplayMode] = useState('table') // 'table' | 'cards'
  const [isFullscreen, setIsFullscreen] = useState(false)
  const [loading, setLoading] = useState(true)
  const [planLoading, setPlanLoading] = useState(false)
  const [error, setError] = useState(null)

  useEffect(() => {
    const timer = setInterval(() => setCurrentTime(new Date()), 1000)
    return () => clearInterval(timer)
  }, [])

  useEffect(() => {
    const onFullscreenChange = () => setIsFullscreen(!!document.fullscreenElement)
    document.addEventListener('fullscreenchange', onFullscreenChange)
    return () => document.removeEventListener('fullscreenchange', onFullscreenChange)
  }, [])

  const loadExamPlan = useCallback(async (examId, fallbackExam = null) => {
    if (!examId) {
      setHallArrangements([])
      return
    }
    setPlanLoading(true)
    try {
      const planRes = await examsApi.getSeatingPlan(examId)
      const assignments = planRes.data?.assignments || []

      // Group by Classroom -> Branch
      const roomMap = new Map()

      assignments.forEach((a) => {
        const room = a.roomNumber || a.classroom?.roomNumber || 'Unknown'
        const building = a.building || a.classroom?.building || 'Main Block'
        const floor = a.floor ?? a.classroom?.floor ?? 0
        const rollNumber = (a.rollNumber || a.student?.rollNumber || '').trim().toUpperCase()
        const studentName =
          a.studentName ||
          [a.student?.firstName, a.student?.lastName].filter(Boolean).join(' ') ||
          rollNumber
        const department = a.department || a.student?.department || ''
        const semester = a.semester ?? a.student?.semester ?? fallbackExam?.semester ?? null
        const branchCode = a.branchCode || a.student?.branchCode || ''
        const subjectCode = a.subjectCode || a.student?.subjectCode || ''
        const subjectName = a.subjectName || a.student?.subjectName || ''
        const examType = a.examType || a.student?.examType || ''
        const seatLabel = a.seatLabel || `R${a.row + 1}-C${a.col + 1}`

        const semPrefix = semester ? `S${semester}` : ''
        const branchCore = branchCode || department || 'General'
        const branchHead = semPrefix ? `${semPrefix} - ${branchCore}` : branchCore
        const branchLabel = subjectCode ? `${branchHead} (${subjectCode})` : branchHead

        if (!roomMap.has(room)) {
          roomMap.set(room, {
            roomNumber: room,
            building,
            floor,
            totalCandidates: 0,
            students: [],
            branchesMap: new Map(),
          })
        }

        const roomEntry = roomMap.get(room)
        roomEntry.totalCandidates += 1
        roomEntry.students.push({
          rollNumber,
          studentName,
          department,
          branchLabel,
          subjectCode,
          subjectName,
          examType,
          seatLabel,
        })

        if (!roomEntry.branchesMap.has(branchLabel)) {
          roomEntry.branchesMap.set(branchLabel, {
            branchLabel,
            department,
            subjectCode,
            subjectName,
            rolls: [],
            students: [],
          })
        }
        const branchEntry = roomEntry.branchesMap.get(branchLabel)
        if (rollNumber) branchEntry.rolls.push(rollNumber)
        branchEntry.students.push({ rollNumber, studentName, seatLabel })
      })

      const arranged = Array.from(roomMap.values())
        .map((entry) => {
          const sortedStudents = [...entry.students].sort((s1, s2) =>
            compareRegisterNumbers(s1.rollNumber, s2.rollNumber)
          )
          const firstRoll = sortedStudents[0]?.rollNumber || '—'
          const lastRoll = sortedStudents[sortedStudents.length - 1]?.rollNumber || '—'

          const branches = Array.from(entry.branchesMap.values())
            .map((b) => ({
              branchLabel: b.branchLabel,
              department: b.department,
              subjectCode: b.subjectCode,
              subjectName: b.subjectName,
              registerRanges: formatRegisterRanges(b.rolls),
              count: b.rolls.length,
              students: b.students,
            }))
            .sort((b1, b2) =>
              b1.branchLabel.localeCompare(b2.branchLabel, undefined, { numeric: true })
            )

          return {
            roomNumber: entry.roomNumber,
            building: entry.building,
            floor: entry.floor,
            totalCandidates: entry.totalCandidates,
            rollRange: firstRoll === lastRoll ? firstRoll : `${firstRoll} → ${lastRoll}`,
            branches,
            students: sortedStudents,
          }
        })
        .sort((r1, r2) =>
          r1.roomNumber.localeCompare(r2.roomNumber, undefined, {
            numeric: true,
            sensitivity: 'base',
          })
        )

      setHallArrangements(arranged)
    } catch {
      setHallArrangements([])
    } finally {
      setPlanLoading(false)
    }
  }, [])

  const loadData = useCallback(
    async (preferredExamId = null) => {
      setLoading(true)
      setError(null)
      try {
        const res = await examsApi.getAll()
        const examList = res.data || []
        setExams(examList)

        if (examList.length > 0) {
          const targetExam =
            (preferredExamId && examList.find((e) => String(e.id) === String(preferredExamId))) ||
            examList.find((e) => ['SEATING_GENERATED', 'PUBLISHED'].includes(e.status)) ||
            examList[0]
          setSelectedExamId(String(targetExam.id))
          await loadExamPlan(targetExam.id, targetExam)
        } else {
          setSelectedExamId('')
          setHallArrangements([])
        }
      } catch (err) {
        console.error('Failed to load exams', err)
        setError('Unable to reach the server to fetch notice board data.')
      } finally {
        setLoading(false)
      }
    },
    [loadExamPlan]
  )

  useEffect(() => {
    loadData()
  }, [loadData])

  const handleExamChange = (examId) => {
    setSelectedExamId(examId)
    const examObj = exams.find((e) => String(e.id) === String(examId))
    loadExamPlan(examId, examObj)
  }

  const toggleFullscreen = () => {
    if (!document.fullscreenElement) {
      document.documentElement.requestFullscreen?.()
    } else {
      document.exitFullscreen?.()
    }
  }

  const formatTime = (t) => (t ? String(t).slice(0, 5) : '—')

  const selectedExam = exams.find((e) => String(e.id) === String(selectedExamId))
  const normalizedQuery = searchQuery.trim().toLowerCase()

  const filteredHalls = hallArrangements
    .map((hall) => {
      if (!normalizedQuery) return hall
      const roomMatches =
        hall.roomNumber.toLowerCase().includes(normalizedQuery) ||
        hall.building.toLowerCase().includes(normalizedQuery)
      if (roomMatches) return hall

      const matchingBranches = hall.branches.filter(
        (b) =>
          b.branchLabel.toLowerCase().includes(normalizedQuery) ||
          b.registerRanges.toLowerCase().includes(normalizedQuery) ||
          b.students.some(
            (s) =>
              s.rollNumber.toLowerCase().includes(normalizedQuery) ||
              s.studentName.toLowerCase().includes(normalizedQuery)
          )
      )
      if (matchingBranches.length === 0) return null
      return {
        ...hall,
        branches: matchingBranches,
      }
    })
    .filter(Boolean)

  // Find direct candidate matches for quick lookup banner
  const matchedCandidates = normalizedQuery
    ? hallArrangements.flatMap((hall) =>
        hall.students
          .filter(
            (s) =>
              s.rollNumber.toLowerCase().includes(normalizedQuery) ||
              s.studentName.toLowerCase().includes(normalizedQuery)
          )
          .map((s) => ({ ...s, roomNumber: hall.roomNumber, building: hall.building }))
      )
    : []

  return (
    <div className="min-h-screen bg-slate-950 print:bg-white text-slate-100 print:text-black p-6 md:p-10 print:p-4 flex flex-col justify-between">
      <div>
        {/* Top Controls Bar (hidden when printing) */}
        <div className="print:hidden flex flex-col md:flex-row md:items-center justify-between gap-4 pb-6 border-b border-slate-800">
          <div className="flex items-center gap-4">
            <Link
              to="/"
              className="p-2 bg-slate-900 border border-slate-700 hover:border-slate-500 rounded-xl text-slate-400 hover:text-white transition-colors"
            >
              <ArrowLeft size={20} />
            </Link>
            <div>
              <div className="flex items-center gap-2">
                <span className="w-2.5 h-2.5 rounded-full bg-emerald-500 animate-pulse" />
                <span className="text-xs font-bold uppercase tracking-widest text-emerald-400">
                  Live Examination Hall Notice Board
                </span>
              </div>
              <h1 className="text-2xl md:text-3xl font-extrabold text-white tracking-tight mt-1">
                ExamSeatX Digital Display
              </h1>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2.5">
            {/* Live Clock */}
            <div className="bg-slate-900/90 border border-slate-800 px-4 py-2 rounded-2xl flex items-center gap-3 shadow-lg">
              <div className="text-right">
                <p className="text-xs text-slate-400 flex items-center justify-end gap-1">
                  <Calendar size={12} />
                  {currentTime.toLocaleDateString(undefined, {
                    weekday: 'short',
                    month: 'short',
                    day: 'numeric',
                    year: 'numeric',
                  })}
                </p>
                <p className="text-lg font-bold font-mono text-primary-400 tracking-wider">
                  {currentTime.toLocaleTimeString()}
                </p>
              </div>
              <Clock size={22} className="text-slate-500" />
            </div>

            {/* View Toggle */}
            <div className="bg-slate-900 border border-slate-800 rounded-xl p-1 flex items-center">
              <button
                onClick={() => setDisplayMode('table')}
                className={`px-3 py-2 rounded-lg text-xs font-semibold flex items-center gap-1.5 transition-colors ${
                  displayMode === 'table'
                    ? 'bg-primary-600 text-white'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                <Table2 size={14} /> Arrangement Table
              </button>
              <button
                onClick={() => setDisplayMode('cards')}
                className={`px-3 py-2 rounded-lg text-xs font-semibold flex items-center gap-1.5 transition-colors ${
                  displayMode === 'cards'
                    ? 'bg-primary-600 text-white'
                    : 'text-slate-400 hover:text-white'
                }`}
              >
                <LayoutGrid size={14} /> Hall Cards
              </button>
            </div>

            <button
              onClick={() => window.print()}
              disabled={hallArrangements.length === 0}
              className="px-3.5 py-2.5 bg-slate-900 border border-slate-800 hover:border-slate-700 disabled:opacity-40 rounded-xl text-slate-200 hover:text-white text-xs font-semibold flex items-center gap-1.5 transition-colors"
              title="Print Official Notice Sheet"
            >
              <Printer size={16} /> Print Notice
            </button>

            <button
              onClick={() => loadData(selectedExamId)}
              className="p-2.5 bg-slate-900 border border-slate-800 hover:border-slate-700 rounded-xl text-slate-400 hover:text-white transition-colors"
              title="Refresh Notice Board"
            >
              <RefreshCw size={18} className={loading || planLoading ? 'animate-spin' : ''} />
            </button>

            <button
              onClick={toggleFullscreen}
              className="p-2.5 bg-slate-900 border border-slate-800 hover:border-slate-700 rounded-xl text-slate-400 hover:text-white transition-colors"
              title="Toggle Fullscreen"
            >
              {isFullscreen ? <Minimize2 size={18} /> : <Maximize2 size={18} />}
            </button>
          </div>
        </div>

        {/* Filter & Active Session Header (hidden when printing) */}
        <div className="print:hidden my-6 grid grid-cols-1 md:grid-cols-3 gap-4">
          <div className="md:col-span-2 flex flex-col sm:flex-row gap-3">
            <select
              value={selectedExamId}
              onChange={(e) => handleExamChange(e.target.value)}
              className="input-field bg-slate-900 text-sm font-semibold max-w-sm"
              disabled={exams.length === 0}
            >
              {exams.length === 0 ? (
                <option value="">No exams scheduled</option>
              ) : (
                exams.map((ex) => (
                  <option key={ex.id} value={ex.id}>
                    {ex.subjectCode} - {ex.subjectName}
                  </option>
                ))
              )}
            </select>

            <div className="relative flex-1">
              <Search size={16} className="absolute left-3 top-3 text-slate-500" />
              <input
                type="text"
                placeholder="Search by Register No (e.g. VJC23CS010), Branch (CS), or Room (C-207)..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                className="input-field pl-9 text-sm"
              />
            </div>
          </div>

          {selectedExam && (
            <div className="bg-primary-950/40 border border-primary-500/30 rounded-xl px-4 py-2.5 flex items-center justify-between">
              <div>
                <p className="text-xs text-primary-300 font-semibold uppercase">Exam Session</p>
                <p className="text-sm font-bold text-white">{selectedExam.subjectName}</p>
              </div>
              <span className="text-xs font-mono font-bold text-primary-400 bg-primary-900/50 px-2 py-1 rounded">
                {formatTime(selectedExam.startTime)} - {formatTime(selectedExam.endTime)}
              </span>
            </div>
          )}
        </div>

        {/* Direct Register Number Search Match Banner */}
        {normalizedQuery && matchedCandidates.length > 0 && (
          <div className="print:hidden mb-5 bg-emerald-500/10 border border-emerald-500/30 rounded-xl p-4">
            <p className="text-xs font-bold uppercase tracking-wider text-emerald-400 mb-2">
              Direct Candidate Match ({matchedCandidates.length})
            </p>
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2">
              {matchedCandidates.slice(0, 6).map((c) => (
                <div
                  key={`${c.roomNumber}-${c.rollNumber}`}
                  className="bg-slate-900/80 border border-emerald-500/20 rounded-lg px-3 py-2 flex items-center justify-between text-xs"
                >
                  <div>
                    <span className="font-mono font-bold text-white">{c.rollNumber}</span>
                    <span className="text-slate-400 ml-2">{c.branchLabel}</span>
                  </div>
                  <span className="font-mono font-bold text-emerald-400">
                    {c.roomNumber} ({c.seatLabel})
                  </span>
                </div>
              ))}
            </div>
          </div>
        )}

        {/* Notice Board Body */}
        {error ? (
          <div className="card text-center py-16 border-dashed border-red-800/60">
            <Monitor size={40} className="mx-auto text-red-400 mb-3" />
            <p className="text-lg font-bold text-slate-200">{error}</p>
            <button onClick={() => loadData(selectedExamId)} className="btn-primary mt-4 text-sm">
              Retry Connection
            </button>
          </div>
        ) : loading || planLoading ? (
          <p className="text-center py-20 text-slate-400">Loading hall allocations...</p>
        ) : exams.length === 0 ? (
          <div className="card text-center py-16 border-dashed border-slate-800">
            <Monitor size={40} className="mx-auto text-slate-600 mb-3" />
            <p className="text-lg font-bold text-slate-300">No Exams Scheduled Yet</p>
            <p className="text-xs text-slate-500 mt-1">
              Create an exam and generate seating on the Exams page to publish it here.
            </p>
          </div>
        ) : hallArrangements.length === 0 ? (
          <div className="card text-center py-16 border-dashed border-slate-800">
            <Monitor size={40} className="mx-auto text-slate-600 mb-3" />
            <p className="text-lg font-bold text-slate-300">No Seating Allocated Yet</p>
            <p className="text-xs text-slate-500 mt-1">
              Run the CSP seating engine on the Exams page for{' '}
              <span className="text-slate-300 font-semibold">
                {selectedExam?.subjectName || 'this exam'}
              </span>{' '}
              to publish the allocation to this board.
            </p>
          </div>
        ) : filteredHalls.length === 0 ? (
          <div className="card text-center py-16 border-dashed border-slate-800">
            <Search size={36} className="mx-auto text-slate-600 mb-3" />
            <p className="text-lg font-bold text-slate-300">No Matching Halls or Candidates</p>
            <p className="text-xs text-slate-500 mt-1">
              No room, branch, or register number matched &quot;{searchQuery}&quot;.
            </p>
          </div>
        ) : displayMode === 'table' ? (
          /* Official PDF-Style MAIN SEATING ARRANGEMENT Table */
          <div className="bg-slate-900/90 print:bg-white border border-slate-700 print:border-none rounded-2xl print:rounded-none p-5 md:p-8 print:p-0 shadow-2xl print:shadow-none">
            {/* Arrangement Title Header */}
            <div className="text-center mb-4">
              <p className="text-xs md:text-sm font-semibold text-slate-400 print:text-black uppercase tracking-wider">
                {selectedExam?.subjectCode} — {selectedExam?.subjectName}
              </p>
              <h2 className="text-xl md:text-2xl font-extrabold text-white print:text-black tracking-wide uppercase mt-1">
                MAIN SEATING ARRANGEMENT
              </h2>
            </div>

            {/* Date & Session Bar */}
            <div className="flex items-center justify-between text-xs md:text-sm font-bold text-slate-200 print:text-black mb-2 px-1">
              <span>Date : {formatDateDMY(selectedExam?.examDate)}</span>
              <span>
                Session : {getSessionLabel(selectedExam?.startTime)} (
                {formatTime(selectedExam?.startTime)} - {formatTime(selectedExam?.endTime)})
              </span>
            </div>

            {/* 3-Column Arrangement Table */}
            <div className="overflow-x-auto">
              <table className="w-full border-collapse border-2 border-slate-600 print:border-black text-sm">
                <thead>
                  <tr className="bg-slate-800 print:bg-gray-100 text-slate-100 print:text-black">
                    <th className="border border-slate-600 print:border-black px-3 py-2.5 text-center font-bold whitespace-nowrap w-28">
                      Class Room
                    </th>
                    <th className="border border-slate-600 print:border-black px-3 py-2.5 text-center font-bold whitespace-nowrap w-40">
                      Branch
                    </th>
                    <th className="border border-slate-600 print:border-black px-4 py-2.5 text-center font-bold">
                      Register Number
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {filteredHalls.map((hall) =>
                    hall.branches.map((branch, bIdx) => (
                      <tr
                        key={`${hall.roomNumber}-${branch.branchLabel}`}
                        className="hover:bg-slate-800/40 print:hover:bg-transparent transition-colors"
                      >
                        {bIdx === 0 && (
                          <td
                            rowSpan={hall.branches.length}
                            className="border border-slate-600 print:border-black px-3 py-2.5 text-center align-middle font-extrabold text-base text-white print:text-black bg-slate-900/60 print:bg-white whitespace-nowrap"
                          >
                            <div>{hall.roomNumber}</div>
                            <div className="print:hidden text-[10px] font-normal text-slate-400 mt-0.5">
                              {hall.totalCandidates} seats
                            </div>
                          </td>
                        )}
                        <td className="border border-slate-600 print:border-black px-3 py-2 text-center align-middle font-bold text-primary-300 print:text-black whitespace-nowrap">
                          {branch.branchLabel}
                        </td>
                        <td className="border border-slate-600 print:border-black px-4 py-2 text-center align-middle font-mono text-xs md:text-[13px] leading-relaxed text-slate-100 print:text-black font-semibold">
                          {branch.registerRanges}
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
              </table>
            </div>
          </div>
        ) : (
          /* Hall Cards View */
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
            {filteredHalls.map((hall) => (
              <div
                key={hall.roomNumber}
                className="card border-slate-800 bg-slate-900/90 shadow-2xl relative overflow-hidden flex flex-col justify-between hover:border-primary-500/50 transition-all duration-200"
              >
                <div className="absolute top-0 left-0 right-0 h-1 bg-gradient-to-r from-primary-500 to-indigo-500" />
                <div>
                  <div className="flex items-center justify-between mb-4">
                    <div className="flex items-center gap-2">
                      <div className="w-10 h-10 rounded-xl bg-primary-600/20 border border-primary-500/40 flex items-center justify-center text-primary-400 font-bold">
                        <MapPin size={20} />
                      </div>
                      <div>
                        <h2 className="text-2xl font-black text-white">{hall.roomNumber}</h2>
                        <p className="text-xs text-slate-400">
                          {hall.building} • Floor {hall.floor}
                        </p>
                      </div>
                    </div>
                    <span className="text-xs font-semibold px-2.5 py-1 bg-slate-800 rounded-lg text-slate-300 flex items-center gap-1.5">
                      <Users size={12} className="text-primary-400" />
                      {hall.totalCandidates} Seats
                    </span>
                  </div>

                  <div className="space-y-2 my-3">
                    {hall.branches.map((b) => (
                      <div
                        key={b.branchLabel}
                        className="bg-slate-950/80 border border-slate-800/80 rounded-xl p-3"
                      >
                        <div className="flex items-center justify-between mb-1">
                          <span className="text-xs font-bold text-primary-400">
                            {b.branchLabel}
                          </span>
                          <span className="text-[11px] text-slate-500">{b.count} students</span>
                        </div>
                        <p className="text-xs font-mono text-slate-200 leading-relaxed">
                          {b.registerRanges}
                        </p>
                      </div>
                    ))}
                  </div>
                </div>

                <div className="mt-4 pt-3 border-t border-slate-800/80 flex items-center justify-between text-[11px] text-slate-500">
                  <span>Overall: {hall.rollRange}</span>
                  <span className="text-emerald-400 font-medium">Seating Published</span>
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Footer Info */}
      <footer className="mt-10 pt-4 border-t border-slate-900 print:border-black/20 text-center text-xs text-slate-600 print:text-black">
        ExamSeatX Intelligent Hall Management System • Candidates must be seated 15 minutes before the
        exam commences.
      </footer>
    </div>
  )
}
