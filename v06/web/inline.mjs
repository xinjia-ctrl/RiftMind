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
fs.writeFileSync('../index.html', page)
