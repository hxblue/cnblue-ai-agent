import axios from 'axios'

export const API_BASE_URL = import.meta.env.VITE_API_BASE_URL || 'http://localhost:8123/api'

export const http = axios.create({
  baseURL: API_BASE_URL,
  timeout: 30000,
})

export function buildSseUrl(path, params = {}) {
  const query = new URLSearchParams()

  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') {
      query.append(key, value)
    }
  })

  return `${API_BASE_URL}${path}?${query.toString()}`
}
