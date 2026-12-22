import { defineConfig, loadEnv } from 'vite'
import path from 'path'
import createVitePlugins from './vite/plugins'

// 后端地址，默认 http://localhost:8091；后端端口不同时通过 VITE_APP_PROXY_TARGET 覆盖。
const baseUrl = process.env.VITE_APP_PROXY_TARGET || 'http://localhost:8091'

/** 需要转发的后端路径。 */
const API_PREFIXES = ['/api', '/system', '/monitor', '/profile', '/login', '/logout',
  '/getInfo', '/getRouters', '/captchaImage', '/actuator', '/v3/api-docs',
  // 开放平台：管理台自己不调，但 public/demo 下的外挂示例页要调（同源才能避开 CORS）
  '/openapi',
  // 锁屏解锁、注册、通用上传下载：路径短或没有统一前缀，遗漏时代理会回落为页面导航。
  '/unlockscreen', '/register', '/common']

const proxy = Object.fromEntries(API_PREFIXES.map(p => [p, {
  target: baseUrl,
  changeOrigin: true,
  // 文档导航不代理：浏览器直敲 /system/user 时，请求带 Accept: text/html， 若整个前缀都代理，后端会把它当 API 请求回一句 401 JSON，整页就显示那段 JSON。
  bypass: (req) => (req.headers.accept || '').includes('text/html') ? req.url : undefined,
  // SSE 必须关掉代理缓冲，否则 stage 事件会被攒到最后一次性吐出
  configure: (proxyServer) => {
    proxyServer.on('proxyReq', (proxyReq) => proxyReq.setHeader('Accept-Encoding', 'identity'))
  }
}]))

// https://vitejs.dev/config/
export default defineConfig(({ mode, command }) => {
  const env = loadEnv(mode, process.cwd())
  const { VITE_APP_ENV } = env
  return {
    // 部署生产环境和开发环境下的URL。
    base: VITE_APP_ENV === 'production' ? '/' : '/',
    plugins: createVitePlugins(env, command === 'build'),
    resolve: {
      // https://cn.vitejs.dev/config/#resolve-alias
      alias: {
        // 设置路径
        '~': path.resolve(__dirname, './'),
        // 设置别名
        '@': path.resolve(__dirname, './src')
      },
      // https://cn.vitejs.dev/config/#resolve-extensions
      extensions: ['.mjs', '.js', '.ts', '.jsx', '.tsx', '.json', '.vue']
    },
    // 打包配置
    build: {
      // https://vite.dev/config/build-options.html
      sourcemap: command === 'build' ? false : 'inline',
      outDir: 'dist',
      assetsDir: 'assets',
      chunkSizeWarningLimit: 2000,
      rollupOptions: {
        output: {
          chunkFileNames: 'static/js/[name]-[hash].js',
          entryFileNames: 'static/js/[name]-[hash].js',
          assetFileNames: 'static/[ext]/[name]-[hash].[ext]'
        }
      }
    },
    // vite 相关配置
    server: {
      // 默认端口 3000，避免在 Windows 上绑定 80 需要管理员权限
      port: 3000,
      host: true,
      open: false,
      proxy
    },
    css: {
      postcss: {
        plugins: [
          {
            postcssPlugin: 'internal:charset-removal',
            AtRule: {
              charset: (atRule) => {
                if (atRule.name === 'charset') {
                  atRule.remove()
                }
              }
            }
          }
        ]
      }
    }
  }
})
