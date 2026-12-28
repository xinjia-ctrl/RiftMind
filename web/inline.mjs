// 将编译好的 JS/CSS 内嵌，Safari 双击本地文件时不必跨源加载模块。
import fs from 'node:fs'
const read = (f) => fs.readFileSync('dist/' + f, 'utf8')
const page = read('index.html')
  .replace(
    /<script [^>]*src="([^"]+)"[^>]*><\/script>/,
    (_, f) => '<script type="module">' + read(f).replace(/<\/script/gi, '<\\/script') + '</script>',
  )
  .replace(/<link [^>]*href="([^"]+\.css)"[^>]*>/, (_, f) => '<style>' + read(f) + '</style>')
if (!page.includes('<style>') || page.includes('./assets/')) throw Error('存在未打包的静态文件')
const target='../index.html'
if (process.env.RIFTMIND_CHECK_BUNDLE==='1') {
  if (!fs.existsSync(target) || fs.readFileSync(target,'utf8')!==page) {
    throw Error('首页和源码构建结果不一致。请运行 (cd web && npm run build) 并提交根目录 index.html。')
  }
} else {
  fs.writeFileSync(target,page)
}
