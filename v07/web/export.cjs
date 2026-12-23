// 用已有离线版的数据源生成服务端和网页共用的快照。
const fs = require('node:fs'),
  vm = require('node:vm')
const read = (name) => fs.readFileSync('../../' + name + '.js', 'utf8')
const app = read('app')
const between = (a, b) => {
  const i = app.indexOf(a),
    j = app.indexOf(b, i)
  if (i < 0 || j < 0) throw Error(a)
  return app.slice(i, j)
}
const data = vm.runInNewContext(
  [
    ...['roster', 'guides', 'bans', 'picks'].map(read),
    between('const builds=', 'function levelTable'),
    `({heroes:roster.map(h=>{
 const b=builds[h.id]
 return {...h,guide:guides[h.id]||[],bans:banAdvice[h.id],picks:counterPicks[h.id],
 build:b?{levels:sequence(...b),items:b.slice(2,6),rune:labels[b[6]],secondary:labels[b[7]],gearNote:b[8],runeNote:b[9]}:null}
 }),matches:matchups.map(([ally,enemy,title,...steps])=>({ally,enemy,title,steps})),labels})`,
  ].join('\n'),
)
if (data.heroes.some((h) => !h.bans?.length || !h.picks?.length)) throw Error('缺少选人建议')
fs.writeFileSync('../server/src/main/resources/catalog.json', JSON.stringify(data, null, 2) + '\n')
