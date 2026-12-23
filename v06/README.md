# RiftMind 0.6

## 在 Mac 上使用

双击本目录的 `index.html` 打开 Vue 版，英雄资料和攻略使用内置副本。原画、技能、装备和符文详情需要浏览器联网访问 Riot。上一级目录的旧版入口仍可使用。

启动完整服务时，在本目录执行 `./start.command`，看到 Started RiftMind 后打开 [本地首页](http://127.0.0.1:8096/)。停止时按 Control+C。默认只监听本机。页面右上角的“本地服务”表示已成功从接口读取数据，“离线副本”表示请求失败后使用了内置数据。双击网页会显示“本地数据”。不同浏览器或网址下的收藏各自保存在浏览器中。

脚本需要 JDK 17，优先读取 ~/.m2/repository 中与本版本匹配的依赖。缺失时使用 Maven 构建，首次下载需要联网。用 `./start.command --check` 可在不监听端口的情况下验证 Spring MVC 请求。离线依赖清单限本版本使用，修改 POM 后请重新解析依赖或直接使用 Maven。

## 开发

- `web` 使用 Vue 3、TypeScript 和 Vite，建议 Node 22.12+ 或 24。进入目录后执行 `npm ci`，再执行 `npm run dev`。Vite 会把 /api 代理到 8096。
- `server` 使用 Java 17 和 Spring Boot 4.1。进入目录后执行 `mvn test` 或 `mvn spring-boot:run`。执行 `mvn package` 后运行 `java -jar target/riftmind-0.6.0.jar`。
- 构建时先在 web 执行 `npm run build`。它从项目根目录已有的英雄、推荐、出装和攻略脚本导出 catalog.json，经类型检查后生成 v06/index.html。随后构建后端，页面和数据会打进同一个包。请勿手动编辑生成物。
- 页面启动时读取一次目录快照，在浏览器端即时筛选。后端提供独立查询接口供其他客户端使用。当前无数据库、用户账户或实时胜率采集。

## 只读接口

| GET 路径 | 用途 |
| --- | --- |
| /api/v1/catalog | 完整图鉴、对局和装备名称 |
| /api/v1/heroes?q=鳄鱼&lane=1&detailed=true | 英雄名、称号、别名与位置筛选。0 表示全部，1 到 5 依次代表上野中下辅 |
| /api/v1/heroes/DrMundo | 详情、攻略、禁用和反选建议。英雄 ID 区分大小写 |
| /api/v1/matchups?ally=Gwen&enemy=DrMundo | 格温对蒙多。可只指定一方 |

无效位置返回 400，找不到英雄详情返回 404，无匹配的列表返回空数组。
