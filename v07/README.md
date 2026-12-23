# RiftMind 0.7

## 在 Mac 上启动 MySQL 版

1. 启动 Docker Desktop，等引擎就绪。需要 JDK 17、Docker Compose 和 Maven 或已缓存的依赖。
2. 双击 `mysql.command`。首次启动下载 MySQL 8.4 镜像，在本机 3307 端口创建独立的 riftmind 库，并执行导入和接口检查。
3. 看到 Started RiftMind 后访问 [本地首页](http://127.0.0.1:8096/)。右上角显示 MySQL · v0.7 即为数据库版。修改数据后刷新浏览器即可重新读取。
4. Control+C 停止 Java 服务。数据库会继续运行，在本目录执行 `docker compose stop` 可停止它并保留数据。再次双击脚本可以重新启动。

随机生成的应用密码保存在本目录的 .mysql-password，已被 Git 忽略。请保留该文件，它与 Docker 卷 riftmind_db_data 配套。不要提交密码或分享容器日志。数据库只向本机映射端口。

使用已有 MySQL 8.4 时，请为项目单独创建空库（utf8mb4_bin）和拥有该库建表、外键、读写权限的账号。设置 RIFTMIND_DB_URL（例如 jdbc:mysql://127.0.0.1:3306/riftmind?sslMode=REQUIRED）、RIFTMIND_DB_USER 和 RIFTMIND_DB_PASSWORD 后执行 `./start.command`。配置了数据库但无法连接时，服务会报错退出。

## 数据管理

表定义见 server/src/main/resources/schema.sql。rm_hero 存英雄、位置和别名，rm_guide 存打法，rm_build 存出装加点，rm_label 存装备与符文名称。rm_advice 的 ban 表示我方选该英雄时的禁用建议，pick 表示对方选该英雄时我方的反选。rm_matchup 按我方和对方分别存双向攻略。

仅在 rm_hero 为空时自动导入。首批写入在同一事务内完成并与内置数据逐项比较，通过后提交。后续修改以数据库为准，重新构建网页不会覆盖数据库。当前规模下每次 API 请求在同一事务内读取完整目录，再在内存中筛选。网页只在加载时请求一次。

```sql
SELECT opponent, reason_text, response_text FROM rm_advice
WHERE hero_id='DrMundo' AND kind='ban' ORDER BY seq_no;
```

`./mysql.command --check` 会启动 MySQL、初始化数据库并检查 Spring MVC 返回的来源及数据，不启动 HTTP 服务。无数据库配置时 `./start.command --check` 验证内置数据接口。两种模式均运行 SQLite 内存数据库测试，校验外键失败回滚、往返一致和重启保留修改。

## 不启动 MySQL 的用法

双击本目录的 `index.html` 打开 Vue 版，英雄资料和攻略使用内置副本。原画、技能、装备和符文详情需要浏览器联网访问 Riot。上一级目录的旧版入口仍可使用。

启动完整服务时，在本目录执行 `./start.command`，看到 Started RiftMind 后打开 [本地首页](http://127.0.0.1:8096/)。停止时按 Control+C。默认只监听本机。页面右上角的“本地服务”表示已成功从接口读取数据，“离线副本”表示请求失败后使用了内置数据。双击网页会显示“本地数据”。不同浏览器或网址下的收藏各自保存在浏览器中。

脚本需要 JDK 17，优先读取 ~/.m2/repository 中与本版本匹配的依赖。缺失时使用 Maven 构建，首次下载需要联网。用 `./start.command --check` 可在不监听端口的情况下验证 Spring MVC 请求。离线依赖清单限本版本使用，修改 POM 后请重新解析依赖或直接使用 Maven。

## 开发

- `web` 使用 Vue 3、TypeScript 和 Vite，建议 Node 22.12+ 或 24。进入目录后执行 `npm ci`，再执行 `npm run dev`。Vite 会把 /api 代理到 8096。
- `server` 使用 Java 17 和 Spring Boot 4.1。进入目录后执行 `mvn test` 或 `mvn spring-boot:run`。执行 `mvn package` 后运行 `java -jar target/riftmind-0.7.0.jar`。
- 构建时先在 web 执行 `npm run build`。它从项目根目录已有的英雄、推荐、出装和攻略脚本导出 catalog.json，经类型检查后生成 v06/index.html。随后构建后端，页面和数据会打进同一个包。请勿手动编辑生成物。
- 页面启动时读取一次目录快照，在浏览器端即时筛选。后端提供独立查询接口供其他客户端使用。当前无用户账户或实时胜率采集。

## 只读接口

| GET 路径 | 用途 |
| --- | --- |
| /api/v1/catalog | 完整图鉴、对局和装备名称 |
| /api/v1/heroes?q=鳄鱼&lane=1&detailed=true | 英雄名、称号、别名与位置筛选。0 表示全部，1 到 5 依次代表上野中下辅 |
| /api/v1/heroes/DrMundo | 详情、攻略、禁用和反选建议。英雄 ID 区分大小写 |
| /api/v1/matchups?ally=Gwen&enemy=DrMundo | 格温对蒙多。可只指定一方 |

无效位置返回 400，找不到英雄详情返回 404，无匹配的列表返回空数组。
