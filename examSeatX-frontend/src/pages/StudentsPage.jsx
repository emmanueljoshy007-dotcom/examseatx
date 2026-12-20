import { useState, useEffect } from 'react'
import { Plus, Upload, Search, Trash2, Users, FileDown } from 'lucide-react'
import toast from 'react-hot-toast'
import LoadingSpinner from '../components/LoadingSpinner'
import EmptyState from '../components/EmptyState'
import { studentsApi } from '../api/students'

/**
 * StudentsPage - Full CRUD interface for student management
 *
 * Fields:
 *   Register No, Semester, Branch Code, Department, Exam Type
 */
function StudentsPage() {
  const [students, setStudents] = useState([])
  const [loading, setLoading] = useState(true)
  const [searchQuery, setSearchQuery] = useState('')
  const [showAddForm, setShowAddForm] = useState(false)
  const [csvFile, setCsvFile] = useState(null)
  const [uploading, setUploading] = useState(false)

  // Form state for adding a new student (only the 5 required fields)
  const [formData, setFormData] = useState({
    rollNumber: '',
    semester: '',
    branchCode: '',
    department: '',
    examType: 'Regular',
  })

  useEffect(() => {
    fetchStudents()
  }, [])

  const fetchStudents = async () => {
    try {
      setLoading(true)
      const response = await studentsApi.getAll()
      setStudents(response.data)
    } catch (err) {
      toast.error('Failed to load students. Is the backend running?')
      console.error(err)
    } finally {
      setLoading(false)
    }
  }

  const handleAddStudent = async (e) => {
    e.preventDefault()
    try {
      await studentsApi.create({
        rollNumber: formData.rollNumber.trim().toUpperCase(),
        semester: parseInt(formData.semester, 10),
        branchCode: formData.branchCode.trim().toUpperCase(),
        department: formData.department.trim(),
        examType: formData.examType,
      })
      toast.success(`Student ${formData.rollNumber.trim().toUpperCase()} added!`)
      setShowAddForm(false)
      setFormData({
        rollNumber: '',
        semester: '',
        branchCode: '',
        department: '',
        examType: 'Regular',
      })
      fetchStudents()
    } catch (err) {
      toast.error(err.response?.data?.message || 'Failed to add student')
    }
  }

  const handleDelete = async (id, label) => {
    if (!confirm(`Delete ${label}? This cannot be undone.`)) return
    try {
      await studentsApi.delete(id)
      toast.success(`${label} deleted`)
      setStudents(prev => prev.filter(s => s.id !== id))
    } catch {
      toast.error('Failed to delete student')
    }
  }

  const handleCsvUpload = async () => {
    if (!csvFile) return
    try {
      setUploading(true)
      const response = await studentsApi.uploadCsv(csvFile)
      toast.success(response.data.message || `Successfully imported ${response.data.importedCount} students!`)
      setCsvFile(null)
      fetchStudents()
    } catch (err) {
      toast.error(err.response?.data?.message || 'File upload failed. Please check the file format.')
    } finally {
      setUploading(false)
    }
  }

  const downloadSampleCsv = () => {
    const csvContent =
      "registerNo,semester,branchCode,department,examType\n" +
      "REG2024001,5,CS,Computer Science,Regular\n" +
      "REG2024002,5,EC,Electronics,Regular\n" +
      "REG2024003,7,IT,Information Technology,Supplementary\n" +
      "REG2024004,7,IT,Information Technology,Regular\n"

    const blob = new Blob([csvContent], { type: 'text/csv;charset=utf-8;' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.setAttribute('download', 'students_template.csv')
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
  }

  // Filter students by search query
  const q = searchQuery.toLowerCase()
  const filteredStudents = students.filter(s =>
    s.rollNumber?.toLowerCase().includes(q) ||
    String(s.semester || '').toLowerCase().includes(q) ||
    s.branchCode?.toLowerCase().includes(q) ||
    s.department?.toLowerCase().includes(q) ||
    s.examType?.toLowerCase().includes(q)
  )

  if (loading) {
    return (
      <div className="flex items-center justify-center h-64">
        <LoadingSpinner size="lg" message="Loading students..." />
      </div>
    )
  }

  return (
    <div className="space-y-6 animate-fade-in">
      {/* Page Header */}
      <div className="flex items-center justify-between">
        <div>
          <h1 className="text-2xl font-bold text-slate-100">Students</h1>
          <p className="text-slate-400 mt-1">{students.length} students registered</p>
        </div>
        <div className="flex flex-wrap gap-3">
          {/* Download Sample CSV */}
          <button
            onClick={downloadSampleCsv}
            className="btn-secondary flex items-center gap-2 text-xs"
            title="Download CSV format template"
          >
            <FileDown size={15} />
            Sample CSV Template
          </button>

          {/* CSV / Excel Upload */}
          <label className="btn-secondary cursor-pointer flex items-center gap-2 text-xs">
            <Upload size={15} />
            {csvFile ? `Selected: ${csvFile.name}` : 'Upload Excel / CSV'}
            <input
              type="file"
              accept=".csv,text/csv,.xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,.xls,application/vnd.ms-excel"
              className="hidden"
              onChange={(e) => {
                if (e.target.files && e.target.files[0]) {
                  setCsvFile(e.target.files[0])
                  e.target.value = ''
                }
              }}
            />
          </label>
          {csvFile && (
            <button
              onClick={handleCsvUpload}
              disabled={uploading}
              className="btn-primary flex items-center gap-2 text-xs font-bold animate-pulse"
            >
              <Upload size={14} />
              {uploading ? 'Importing...' : 'Confirm Upload'}
            </button>
          )}
          <button
            onClick={() => setShowAddForm(!showAddForm)}
            className="btn-primary flex items-center gap-2 text-xs"
          >
            <Plus size={15} />
            Add Student
          </button>
        </div>
      </div>

      {/* Add Student Form */}
      {showAddForm && (
        <div className="card animate-slide-up">
          <h3 className="text-slate-200 font-semibold mb-4">Add New Student</h3>
          <form onSubmit={handleAddStudent} className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <div>
              <label className="block text-slate-400 text-sm mb-1">Register No *</label>
              <input
                type="text"
                required
                placeholder="e.g., REG2024001"
                className="input-field font-mono"
                value={formData.rollNumber}
                onChange={e => setFormData(p => ({ ...p, rollNumber: e.target.value }))}
              />
            </div>
            <div>
              <label className="block text-slate-400 text-sm mb-1">Semester *</label>
              <input
                type="number"
                required
                min="1"
                max="8"
                placeholder="e.g., 5"
                className="input-field"
                value={formData.semester}
                onChange={e => setFormData(p => ({ ...p, semester: e.target.value }))}
              />
            </div>
            <div>
              <label className="block text-slate-400 text-sm mb-1">Branch Code *</label>
              <input
                type="text"
                required
                placeholder="e.g., CS, IT, EC"
                className="input-field font-mono uppercase"
                value={formData.branchCode}
                onChange={e => setFormData(p => ({ ...p, branchCode: e.target.value }))}
              />
            </div>
            <div>
              <label className="block text-slate-400 text-sm mb-1">Department *</label>
              <input
                type="text"
                required
                placeholder="e.g., Computer Science"
                className="input-field"
                value={formData.department}
                onChange={e => setFormData(p => ({ ...p, department: e.target.value }))}
              />
            </div>
            <div className="md:col-span-2">
              <label className="block text-slate-400 text-sm mb-1">Exam Type *</label>
              <select
                required
                className="input-field"
                value={formData.examType}
                onChange={e => setFormData(p => ({ ...p, examType: e.target.value }))}
              >
                <option value="Regular">Regular</option>
                <option value="Supplementary">Supplementary</option>
                <option value="Improvement">Improvement</option>
                <option value="Internal">Internal</option>
                <option value="Special">Special</option>
              </select>
            </div>
            <div className="md:col-span-2 flex gap-3 justify-end">
              <button
                type="button"
                onClick={() => setShowAddForm(false)}
                className="btn-secondary"
              >
                Cancel
              </button>
              <button type="submit" className="btn-primary">
                Add Student
              </button>
            </div>
          </form>
        </div>
      )}

      {/* Search Bar */}
      <div className="relative">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-slate-500" />
        <input
          type="text"
          placeholder="Search by register no, semester, branch code, department, or exam type..."
          className="input-field pl-9"
          value={searchQuery}
          onChange={e => setSearchQuery(e.target.value)}
        />
      </div>

      {/* Students Table */}
      {filteredStudents.length === 0 ? (
        <EmptyState
          icon={Users}
          title="No students found"
          description={searchQuery ? 'Try a different search term.' : 'Add your first student or upload an Excel/CSV file.'}
          action={
            !searchQuery && (
              <button onClick={() => setShowAddForm(true)} className="btn-primary flex items-center gap-2">
                <Plus size={16} /> Add Student
              </button>
            )
          }
        />
      ) : (
        <div className="card overflow-hidden p-0">
          <table className="w-full">
            <thead>
              <tr className="border-b border-slate-700">
                <th className="text-left text-slate-400 text-xs font-medium uppercase tracking-wider px-6 py-3">Register No</th>
                <th className="text-left text-slate-400 text-xs font-medium uppercase tracking-wider px-6 py-3">Semester</th>
                <th className="text-left text-slate-400 text-xs font-medium uppercase tracking-wider px-6 py-3">Branch Code</th>
                <th className="text-left text-slate-400 text-xs font-medium uppercase tracking-wider px-6 py-3">Department</th>
                <th className="text-left text-slate-400 text-xs font-medium uppercase tracking-wider px-6 py-3">Exam Type</th>
                <th className="text-right text-slate-400 text-xs font-medium uppercase tracking-wider px-6 py-3">Actions</th>
              </tr>
            </thead>
            <tbody>
              {filteredStudents.map((student, index) => (
                <tr
                  key={student.id}
                  className={`border-b border-slate-700/50 hover:bg-slate-700/30 transition-colors ${
                    index % 2 === 0 ? 'bg-slate-800/20' : ''
                  }`}
                >
                  <td className="px-6 py-3">
                    <span className="font-mono text-primary-400 text-sm">{student.rollNumber}</span>
                  </td>
                  <td className="px-6 py-3 text-slate-300 text-sm">Sem {student.semester}</td>
                  <td className="px-6 py-3">
                    <span className="font-mono text-xs px-2 py-0.5 rounded bg-slate-700/70 text-slate-200">
                      {student.branchCode || '—'}
                    </span>
                  </td>
                  <td className="px-6 py-3 text-slate-400 text-sm">{student.department}</td>
                  <td className="px-6 py-3">
                    <span className="px-2 py-0.5 rounded bg-primary-500/10 text-primary-400 text-xs font-medium">
                      {student.examType || 'Regular'}
                    </span>
                  </td>
                  <td className="px-6 py-3 text-right">
                    <button
                      onClick={() => handleDelete(student.id, student.rollNumber)}
                      className="text-slate-500 hover:text-red-400 transition-colors p-1"
                    >
                      <Trash2 size={15} />
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

export default StudentsPage
