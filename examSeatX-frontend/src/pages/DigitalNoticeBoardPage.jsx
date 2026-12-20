import { useState, useEffect, useCallback } from 'react'
import { Monitor, Clock, Calendar, MapPin, Users, Search, Maximize2, Minimize2, ArrowLeft, RefreshCw, BookOpen } from 'lucide-react'
import { Link } from 'react-router-dom'
import { examsApi } from '../api/exams'

/**
 * DigitalNoticeBoardPage - Module 9: User Feedback & Display Module
 *
 * Designed specifically for large monitors, TV kiosks, and projection screens
 * in the university examination entrance lobby.
 *
 * Shows real-time hall assignments, roll number ranges, subjects, and schedules.
 */
export default function DigitalNoticeBoardPage() {
  const [currentTime, setCurrentTime] = useState(new Date())
  const [exams, setExams] = useState([])
  const [selectedExamId, setSelectedExamId] = useState('')
  const [hallSummaries, setHallSummaries] = useState([])
  const [searchQuery, setSearchQuery] = useState('')
  const [isFullscreen, setIsFullscreen] = useState(false)
  const [loading, setLoading] = useState(true)
  const [planLoading, setPlanLoading] = useState(false)
  const [error, setError] = useState(null)

  // Live clock
  useEffect(() => {
    const timer = setInterval(() => setCurrentTime(new Date()), 1000)
    return () => clearInterval(timer)
  }, [])

  // Keep fullscreen icon synced if user exits via Esc
  useEffect(() => {
    const onFullscreenChange = () => setIsFullscreen(!!document.fullscreenElement)
    document.addEventListener('fullscreenchange', onFullscreenChange)
    return () => document.removeEventListener('fullscreenchange', onFullscreenChange)
  }, [])

  const loadExamPlan = useCallback(async (examId) => {
    if (!examId) {
      setHallSummaries([])
      return
    }
    setPlanLoading(true)
    try {
      const planRes = await examsApi.getSeatingPlan(examId)
      const assignments = planRes.data?.assignments || []

      // Group assignments by Classroom
      const map = new Map()
      assignments.forEach((a) => {
        const room = a.roomNumber || a.classroom?.roomNumber || 'Unknown'
        const building = a.building || a.classroom?.building || 'Main Block'
        const floor = a.floor ?? a.classroom?.floor ?? 0
        const rollNumber = a.rollNumber || a.student?.rollNumber || ''
        const studentName =
          a.studentName ||
          [a.student?.firstName, a.student?.lastName].filter(Boolean).join(' ') ||
          'Candidate'
        const department = a.department || a.student?.department || ''
        const subjectCode = a.subjectCode || a.student?.subjectCode || ''
        const subjectName = a.subjectName || a.student?.subjectName || ''

        if (!map.has(room)) {
          map.set(room, {
            roomNumber: room,
            building,
            floor,
            students: [],
            departments: new Set(),
            subjects: new Set(),
          })
        }
        const entry = map.get(room)
        entry.students.push({
          rollNumber,
          studentName,
          department,
          seatLabel: a.seatLabel || `R${a.row + 1}-C${a.col + 1}`,
          subjectCode,
          subjectName,
        })
        if (department) entry.departments.add(department)
        if (subjectCode || subjectName) {
          const subjLabel =
            subjectCode && subjectName && subjectCode !== subjectName
              ? `${subjectCode} (${subjectName})`
              : subjectCode || subjectName
          entry.subjects.add(subjLabel)
        }
      })

      // Calculate roll number ranges per hall
      const summaries = Array.from(map.values())
        .map((entry) => {
          entry.students.sort((s1, s2) =>
            (s1.rollNumber || '').localeCompare(s2.rollNumber || '', undefined, {
              numeric: true,
              sensitivity: 'base',
            })
          )
          const firstRoll = entry.students[0]?.rollNumber || '—'
          const lastRoll = entry.students[entry.students.length - 1]?.rollNumber || '—'
          return {
            roomNumber: entry.roomNumber,
            building: entry.building,
            floor: entry.floor,
            departments: Array.from(entry.departments).join(', '),
            subjects: Array.from(entry.subjects).join(', '),
            rollRange: firstRoll === lastRoll ? firstRoll : `${firstRoll} → ${lastRoll}`,
            totalCandidates: entry.students.length,
            students: entry.students,
          }
        })
        .sort((h1, h2) =>
          h1.roomNumber.localeCompare(h2.roomNumber, undefined, {
            numeric: true,
            sensitivity: 'base',
          })
        )

      setHallSummaries(summaries)
    } catch {
      setHallSummaries([])
    } finally {
      setPlanLoading(false)
    }
  }, [])

  const loadData = useCallback(async (preferredExamId = null) => {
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
        await loadExamPlan(targetExam.id)
      } else {
        setSelectedExamId('')
        setHallSummaries([])
      }
    } catch (err) {
      console.error('Failed to load exams', err)
      setError('Unable to reach the server to fetch notice board data.')
    } finally {
      setLoading(false)
    }
  }, [loadExamPlan])

  useEffect(() => {
    loadData()
  }, [loadData])

  const handleExamChange = (examId) => {
    setSelectedExamId(examId)
    loadExamPlan(examId)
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

  const filteredSummaries = hallSummaries.filter((h) => {
    if (!normalizedQuery) return true
    return (
      h.roomNumber.toLowerCase().includes(normalizedQuery) ||
      h.building.toLowerCase().includes(normalizedQuery) ||
      h.departments.toLowerCase().includes(normalizedQuery) ||
      h.subjects.toLowerCase().includes(normalizedQuery) ||
      h.students.some(
        (s) =>
          s.rollNumber.toLowerCase().includes(normalizedQuery) ||
          s.studentName.toLowerCase().includes(normalizedQuery)
      )
    )
  })

  return (
    <div className="min-h-screen bg-slate-950 text-slate-100 p-6 md:p-10 flex flex-col justify-between">
      {/* Top Banner & Clock */}
      <div>
        <div className="flex flex-col md:flex-row md:items-center justify-between gap-4 pb-6 border-b border-slate-800">
          <div className="flex items-center gap-4">
            <Link to="/" className="p-2 bg-slate-900 border border-slate-700 hover:border-slate-500 rounded-xl text-slate-400 hover:text-white transition-colors">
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

          <div className="flex items-center gap-3">
            {/* Live Clock */}
            <div className="bg-slate-900/90 border border-slate-800 px-5 py-2.5 rounded-2xl flex items-center gap-4 shadow-lg">
              <div className="text-right">
                <p className="text-xs text-slate-400 flex items-center justify-end gap-1">
                  <Calendar size={12} />
                  {currentTime.toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric', year: 'numeric' })}
                </p>
                <p className="text-xl font-bold font-mono text-primary-400 tracking-wider">
                  {currentTime.toLocaleTimeString()}
                </p>
              </div>
              <Clock size={24} className="text-slate-500" />
            </div>

            <button
              onClick={() => loadData(selectedExamId)}
              className="p-3 bg-slate-900 border border-slate-800 hover:border-slate-700 rounded-2xl text-slate-400 hover:text-white transition-colors"
              title="Refresh Notice Board"
            >
              <RefreshCw size={20} className={loading || planLoading ? 'animate-spin' : ''} />
            </button>

            <button
              onClick={toggleFullscreen}
              className="p-3 bg-slate-900 border border-slate-800 hover:border-slate-700 rounded-2xl text-slate-400 hover:text-white transition-colors"
              title="Toggle Fullscreen"
            >
              {isFullscreen ? <Minimize2 size={20} /> : <Maximize2 size={20} />}
            </button>
          </div>
        </div>

        {/* Filter & Active Session Header */}
        <div className="my-6 grid grid-cols-1 md:grid-cols-3 gap-4">
          <div className="md:col-span-2 flex flex-col sm:flex-row gap-3">
            {/* Exam selector */}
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

            {/* Quick roll search */}
            <div className="relative flex-1">
              <Search size={16} className="absolute left-3 top-3 text-slate-500" />
              <input
                type="text"
                placeholder="Quick filter by Roll Number, Name, Subject, or Room..."
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                className="input-field pl-9 text-sm"
              />
            </div>
          </div>

          {/* Exam time badge */}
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

        {/* Notice Board Cards */}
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
        ) : hallSummaries.length === 0 ? (
          <div className="card text-center py-16 border-dashed border-slate-800">
            <Monitor size={40} className="mx-auto text-slate-600 mb-3" />
            <p className="text-lg font-bold text-slate-300">No Seating Allocated Yet</p>
            <p className="text-xs text-slate-500 mt-1">
              Run the CSP seating engine on the Exams page for{' '}
              <span className="text-slate-300 font-semibold">{selectedExam?.subjectName || 'this exam'}</span>{' '}
              to publish the allocation to this board.
            </p>
          </div>
        ) : filteredSummaries.length === 0 ? (
          <div className="card text-center py-16 border-dashed border-slate-800">
            <Search size={36} className="mx-auto text-slate-600 mb-3" />
            <p className="text-lg font-bold text-slate-300">No Matching Halls or Candidates</p>
            <p className="text-xs text-slate-500 mt-1">
              No room, department, subject, or roll number matched "{searchQuery}".
            </p>
          </div>
        ) : (
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-6">
            {filteredSummaries.map((hall) => {
              const matchedStudents = normalizedQuery
                ? hall.students.filter(
                    (s) =>
                      s.rollNumber.toLowerCase().includes(normalizedQuery) ||
                      s.studentName.toLowerCase().includes(normalizedQuery)
                  )
                : []

              return (
                <div
                  key={hall.roomNumber}
                  className="card border-slate-800 bg-slate-900/90 shadow-2xl relative overflow-hidden flex flex-col justify-between hover:border-primary-500/50 transition-all duration-200"
                >
                  <div className="absolute top-0 left-0 right-0 h-1 bg-gradient-to-r from-primary-500 to-indigo-500" />

                  <div>
                    {/* Hall Title & Floor */}
                    <div className="flex items-center justify-between mb-4">
                      <div className="flex items-center gap-2">
                        <div className="w-10 h-10 rounded-xl bg-primary-600/20 border border-primary-500/40 flex items-center justify-center text-primary-400 font-bold">
                          <MapPin size={20} />
                        </div>
                        <div>
                          <h2 className="text-2xl font-black text-white">{hall.roomNumber}</h2>
                          <p className="text-xs text-slate-400">{hall.building} • Floor {hall.floor}</p>
                        </div>
                      </div>
                      <span className="text-xs font-semibold px-2.5 py-1 bg-slate-800 rounded-lg text-slate-300 flex items-center gap-1.5">
                        <Users size={12} className="text-primary-400" />
                        {hall.totalCandidates} Seats
                      </span>
                    </div>

                    {/* Roll Range Callout */}
                    <div className="bg-slate-950/80 border border-slate-800/80 rounded-xl p-4 my-3 text-center">
                      <span className="text-[11px] font-bold uppercase tracking-wider text-slate-400">
                        Roll Number Range
                      </span>
                      <p className="text-lg font-mono font-extrabold text-primary-400 tracking-wide mt-1">
                        {hall.rollRange}
                      </p>
                    </div>

                    {/* Quick Match Highlight when filtering by roll/name */}
                    {matchedStudents.length > 0 && (
                      <div className="bg-emerald-500/10 border border-emerald-500/30 rounded-xl p-3 my-3 space-y-1">
                        <span className="text-[10px] font-bold uppercase tracking-wider text-emerald-400">
                          Matched Candidate{matchedStudents.length > 1 ? 's' : ''}
                        </span>
                        {matchedStudents.slice(0, 4).map((s) => (
                          <p key={s.rollNumber} className="text-xs font-mono text-emerald-200 flex justify-between gap-2">
                            <span className="truncate">{s.rollNumber} • {s.studentName}</span>
                            <span className="font-bold text-emerald-400 shrink-0">{s.seatLabel}</span>
                          </p>
                        ))}
                        {matchedStudents.length > 4 && (
                          <p className="text-[11px] text-emerald-400/80">
                            +{matchedStudents.length - 4} more in this hall
                          </p>
                        )}
                      </div>
                    )}

                    {/* Departments & Subjects seated */}
                    <div className="mt-3 space-y-2">
                      {hall.departments && (
                        <div>
                          <span className="text-[11px] font-semibold text-slate-400">Departments:</span>
                          <p className="text-xs text-slate-200 font-medium mt-0.5">{hall.departments}</p>
                        </div>
                      )}
                      {hall.subjects && (
                        <div>
                          <span className="text-[11px] font-semibold text-slate-400 flex items-center gap-1">
                            <BookOpen size={11} className="text-primary-400" /> Subjects:
                          </span>
                          <p className="text-xs text-primary-300 font-medium mt-0.5">{hall.subjects}</p>
                        </div>
                      )}
                    </div>
                  </div>

                  <div className="mt-5 pt-3 border-t border-slate-800/80 flex items-center justify-between text-[11px] text-slate-500">
                    <span>Entry: {hall.building}</span>
                    <span className="text-emerald-400 font-medium">Seating Published</span>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </div>

      {/* Footer Info */}
      <footer className="mt-10 pt-4 border-t border-slate-900 text-center text-xs text-slate-600">
        ExamSeatX Intelligent Hall Management System • Candidates must be seated 15 minutes before the exam commences.
      </footer>
    </div>
  )
}
