import http from './http'

export const bookApi = {
  page: (params: any) => http.get('/admin/books', { params }) as Promise<any>,
  detail: (id: string) => http.get(`/admin/books/${id}`) as Promise<any>,
  create: (data: any) => http.post('/admin/books', data) as Promise<any>,
  update: (id: string, data: any) => http.put(`/admin/books/${id}`, data) as Promise<any>,
  remove: (id: string) => http.delete(`/admin/books/${id}`) as Promise<any>,
  publish: (id: string) => http.put(`/admin/books/${id}/publish`) as Promise<any>,
  unpublish: (id: string) => http.put(`/admin/books/${id}/unpublish`) as Promise<any>
}

export const chapterApi = {
  // 章节列表：bookId/status 均可选（F2）；跨书待复核视图只传 status=PENDING_REVIEW，不传 bookId
  list: (bookId?: string, status?: string) =>
    http.get('/admin/chapters', { params: { bookId, status } }) as Promise<any[]>,
  detail: (id: string) => http.get(`/admin/chapters/${id}`) as Promise<any>,
  create: (data: any) => http.post('/admin/chapters', data) as Promise<any>,
  update: (id: string, data: any) => http.put(`/admin/chapters/${id}`, data) as Promise<any>,
  remove: (id: string) => http.delete(`/admin/chapters/${id}`) as Promise<any>,
  publish: (id: string) => http.put(`/admin/chapters/${id}/publish`) as Promise<any>,
  review: (id: string, data: { action: string; remark?: string }) =>
    http.put(`/admin/chapters/${id}/review`, data) as Promise<any>
}

export const auditLogApi = {
  page: (params: any) => http.get('/admin/audit-logs', { params }) as Promise<any>
}

export const commentAdminApi = {
  page: (params: any) => http.get('/admin/comments', { params }) as Promise<any>,
  hide: (id: string) => http.put(`/admin/comments/${id}/hide`) as Promise<any>,
  restore: (id: string) => http.put(`/admin/comments/${id}/restore`) as Promise<any>,
  remove: (id: string) => http.delete(`/admin/comments/${id}`) as Promise<any>
}

export const contentSecurityApi = {
  stats: () => http.get('/admin/content-security/stats') as Promise<any>
}

export const authorApi = {
  page: (params: any) => http.get('/admin/authors', { params }) as Promise<any>,
  all: () => http.get('/admin/authors/all') as Promise<any[]>,
  create: (data: any) => http.post('/admin/authors', data) as Promise<any>,
  update: (id: string, data: any) => http.put(`/admin/authors/${id}`, data) as Promise<any>,
  remove: (id: string) => http.delete(`/admin/authors/${id}`) as Promise<any>,
  audit: (id: string, data: any) => http.put(`/admin/authors/${id}/audit`, data) as Promise<any>
}

export const categoryApi = {
  tree: () => http.get('/admin/categories') as Promise<any[]>,
  all: () => http.get('/admin/categories/all') as Promise<any[]>,
  create: (data: any) => http.post('/admin/categories', data) as Promise<any>,
  update: (id: string, data: any) => http.put(`/admin/categories/${id}`, data) as Promise<any>,
  remove: (id: string) => http.delete(`/admin/categories/${id}`) as Promise<any>
}

export const sensitiveWordApi = {
  page: (params: any) => http.get('/admin/sensitive-words', { params }) as Promise<any>,
  add: (word: string) => http.post('/admin/sensitive-words', { word }) as Promise<any>,
  addBatch: (words: string[]) => http.post('/admin/sensitive-words/batch', { words }) as Promise<any>,
  update: (id: string, enabled: number) => http.put(`/admin/sensitive-words/${id}`, { enabled }) as Promise<any>,
  remove: (id: string) => http.delete(`/admin/sensitive-words/${id}`) as Promise<any>
}

export const uploadApi = {
  cover: (file: File) => {
    const form = new FormData()
    form.append('file', file)
    return http.post('/admin/upload/cover', form, {
      headers: { 'Content-Type': 'multipart/form-data' }
    }) as Promise<string>
  }
}
