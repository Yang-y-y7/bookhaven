import axios from 'axios'
import { ElMessage } from 'element-plus'

const http = axios.create({ baseURL: '/api', timeout: 20000 })

http.interceptors.request.use((config) => {
  const token = localStorage.getItem('rv_portal_token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

http.interceptors.response.use(
  (response) => {
    const body = response.data
    if (body && typeof body.code === 'number') {
      if (body.code !== 0) {
        ElMessage.error(body.message || '请求失败')
        return Promise.reject(new Error(body.message || '请求失败'))
      }
      return body.data
    }
    return body
  },
  (error) => {
    const status = error.response?.status
    const url = String(error.config?.url || '')
    const isAuthRequest = url.includes('/auth/login') || url.includes('/auth/register')
    if (status === 401) {
      if (isAuthRequest) {
        ElMessage.error(error.response?.data?.message || '用户名或密码错误')
      } else {
        // 本地本来就没有 token = 匿名访问了一个需登录的接口（例如付费墙页查解锁商品）。
        // 这种情况不能整页跳登录：读者正停在「付费章节」这个正常页面形态上，跳走等于把付费墙吞掉。
        // 只在「有 token 却被判 401」时按会话失效处理，那才是真的需要重新登录。
        const hadToken = !!localStorage.getItem('rv_portal_token')
        localStorage.removeItem('rv_portal_token')
        localStorage.removeItem('rv_portal_refresh')
        if (!hadToken) return Promise.reject(error)
        ElMessage.warning('请先登录')
        if (location.pathname !== '/login') {
          location.href = `/login?redirect=${encodeURIComponent(location.pathname + location.search)}`
        }
      }
    } else {
      // 业务错误码：GlobalExceptionHandler 对 6xxxx 一律映射 HTTP 4xx，
      // axios 只会走 error 分支（不会进上面的业务成功分支），所以业务码必须在这里透出。
      // 挂到 bizCode 而不是覆盖 error.code——AxiosError 自带的 code 是 'ERR_BAD_REQUEST' 这类字符串。
      const bizCode = error.response?.data?.code
      if (typeof bizCode === 'number') error.bizCode = bizCode
      // 60001「本章节需要解锁后阅读」不是故障，而是阅读器付费墙要展示的正常页面状态。
      // 弹红色 toast 会让人以为加载失败；登录回跳等场景重复挂载时还会叠出多条。
      // 调用方（Reader）读 bizCode 决定渲染解锁面板，所以只静音、不吞错。
      if (bizCode === 60001) return Promise.reject(error)
      ElMessage.error(error.response?.data?.message || error.message || '网络错误')
    }
    return Promise.reject(error)
  }
)

export default http
