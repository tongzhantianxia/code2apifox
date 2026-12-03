# Code2Apifox

一个自用的 IntelliJ IDEA 插件，只做两件事：

1. **扫描 Java 源码 → 生成 OpenAPI 3.0 文档**
2. **把文档一键上传到 Apifox**

支持通过设置界面或扩展点接入**自定义注解**，因此 Spring MVC / JAX-RS 之外的任何私有框架注解都能映射。

---

## 安装

```bash
export GRADLE_USER_HOME="$PWD/.gradle-home"   # macOS 上必须，见下方“常见问题”
./gradlew buildPlugin
```

产物：`build/distributions/code2apifox-1.0.9.zip`

在 IDEA 中 `Settings → Plugins → ⚙ → Install Plugin from Disk...` 选择该 zip，重启后生效。

要求：IntelliJ IDEA 2026.3（build 263）及以上，JDK 25。

---

## 使用

1. 打开 `Settings → Tools → Code2Apifox`，填写：
   - **API 访问令牌**：Apifox → 头像 → 账号设置 → API 访问令牌
   - 填好后点 **刷新**，从下拉框里依次选择 **团队 → 项目 → 模块**

   不需要再手动抄项目 ID。选中某个模块后，接口会上传到这个模块的「接口」里，数据模型会进入该模块的「数据模型」。Apifox 里新建了项目或模块，点一下刷新即可重新读取。

   如果所有接口共用一个前缀（例如 `/de2api`），到 **扫描范围** 页的「URL 前缀」里填上即可，它会作为 BasePath 写进文档。
2. 在项目树里右键选择 Controller 所在目录（或 `src/main/java`）：
   - **生成 OpenAPI 文档**：弹窗预览 JSON，可复制或另存为 `openapi.json`
   - **上传到 Apifox**：扫描后直接调用导入接口

两个动作同样出现在 `Tools` 菜单里；在 `Tools` 菜单里使用时由于没有选中项，会扫描整个项目根目录。

3. 如果执行后没有反应，先运行 **检查扫描环境**（同样在右键菜单和 `Tools` 菜单里）。它会列出：扫描目录、PSI 解析状态、Java 文件与类数量、控制器注解配置、识别到的接口清单。多数"没反应"都能靠它定位。

---

## 自定义注解

### 方式一：设置界面（推荐）

`Settings → Tools → Code2Apifox → 自定义注解`，新增规则后选择「用途」：

| 用途 | 含义 |
| --- | --- |
| 路由 | 方法上的路由注解，决定 URL 与 HTTP 方法 |
| 控制器 | 类级标记，识别哪些类是 Controller |
| 参数 | 单个参数绑定（query / path / header / cookie） |
| 请求体 | 整个参数作为 RequestBody |
| 描述 | 方法描述文本 |
| 分组 | 生成的 Tag |
| 必填 | 参数必填 |
| 忽略 | 带该注解的字段不写入数据模型 |

每条规则还可以指定：路径属性名（默认 `value`）、HTTP 方法（固定值或从枚举属性读取）、参数所在位置、名称属性、必填属性、描述属性。

内置规则（Spring MVC、JAX-RS、Swagger/Springfox 描述注解）始终生效，**用户规则优先级更高**，同名注解会被覆盖。

### 路径拼接规则

与 URL 有关的注解（内置的 `@RequestMapping` / `@Path`，以及自定义的「路由」类规则）出现在**类上**时，一律作为前缀拼接在方法路径前面，与方法上的注解是方法级还是类级无关：

```java
@RequestMapping("/api")
@Prefix("/v1")           // 自定义规则，target=route
public class OrderController {

    @MyRoute(path = "/orders")   // 自定义规则，target=route
    public String list() { ... } // → /api/v1/orders
}
```

- 多个类级注解按**源码书写顺序**依次拼接；同一注解的多个值是**并列候选**，与方法路径做笛卡尔积。`@RequestMapping({"/a","/b"})` + `@GetMapping("/x")` → `/a/x`、`/b/x`。
- 方法上只写了路径注解、没有写 HTTP 方法注解时，该方法仍然算一个接口（动词按 `GET` 兜底）。
- 类上带路径注解即视为控制器，即使没有 `@RestController` / `@Controller`，因此在「要求控制器注解」开启时也能被扫描到。
- 路径拼接后会合并重复斜杠，`/a/` + `/b` 与 `/a` + `b` 都得到 `/a/b`。

### 继承与接口

接口或父类上声明的路径注解同样参与拼接，顺序是**实现类自身 → 最近父类型**：

```java
@RequestMapping("/api")
public interface OrderApi {
    @GetMapping("/orders")
    String list();
}

@RestController
@RequestMapping("/v1")
public class OrderController implements OrderApi {
    @Override
    public String list() { ... }   // → /v1/api/orders
}
```

- 实现类重写方法时不必重复写路由注解，接口上的 `@GetMapping` 依然生效。
- 实现类与接口各带一个类级路径注解时，两个片段都会出现在 URL 里。
- 同一个「方法 + 路径」只会生成一个接口，接口与实现类重复声明不会产生重复条目。

### 接口与实现分处两个模块

常见做法是把 `XxxApi` 接口放在 SDK 模块、把 `@RestController` 实现放在业务模块。此时扫描哪一侧都得到同样的结果：

```java
// sdk 模块
@Tag(name = "Agent 对话")
public interface AgentApi {
    @Operation(summary = "发送消息（SSE）")
    @PostMapping("/chat")
    ResponseEntity<?> chat(@RequestBody AgentChatRequest request);
}

// core 模块
@RestController
@RequestMapping("/agent")
public class AgentServer implements AgentApi { ... }
```

扫描 `AgentApi` 时，插件会通过 `ClassInheritorsSearch` 在整个工程里找到实现类 `AgentServer`，用它的 `/agent` 前缀补全 URL，得到 `POST /agent/chat`；`@Tag` 与 `@Operation` 仍取自接口。如果工程里存在多个实现类且各自前缀不同，这些前缀会各生成一条接口（`/agent/chat`、`/v2/agent/chat`），符合「同一份 API 由多个实现注册到不同前缀」的实际部署。

### URL 前缀与 BasePath

设置 → Code2Apifox → 扫描范围 里只有一个「URL 前缀」输入框，两种写法可以混用、用英文逗号分隔：

```
/de2api
/de2api, InventoryApi=/inventory, ReportApi=/report
```

- **不带等号**的项是统一前缀（BasePath）：写 `/de2api` 即可，开头结尾的斜杠会自动规整。它会写进 OpenAPI 的 `servers`，配合「上传时拼接 BasePath 前缀」开关决定 Apifox 里最终的 URL 前缀。
- **带等号**的项（`类名=前缀`）是给「源码里查不到前缀」的类兜底：有些接口只以 SDK 的形式发布，工程里**没有实现类**，也就无处读取 `@RequestMapping`。右值为空表示该类确实不加前缀。
- 类名可以写**全限定名**，用来区分不同包下的同名接口；只写简单名则匹配所有同名类。
- 兜底只在自动推断不出来时生效：能读到前缀时以源码为准。
- 带前缀兜底的类会被当作 API 处理，即使没有 `@RestController`、即使打开着「要求控制器注解」。

### 方式二：扩展点（给其他插件用）

`plugin.xml` 里声明：

```xml
<extensions defaultExtensionNs="com.jerry.code2apifox">
    <annotationRules implementation="com.acme.MyRuleProvider"/>
</extensions>
```

```java
public class MyRuleProvider implements AnnotationRuleProvider {
    @Override
    public List<AnnotationRule> getRules() {
        AnnotationRule rule = new AnnotationRule("route", "MyGet");
        rule.pathAttribute = "path";
        rule.httpMethod = "GET";
        return List.of(rule);
    }
}
```

第三方 Provider 抛异常不会影响扫描，`RuleMapper.contributedRules()` 逐个隔离捕获。

---

## 类型解析能力

- 泛型折叠：`Result<User>` → `components.schemas.Result_User`
- 自动解包：`Optional`、`ResponseEntity`、`CompletableFuture`、`Mono`、`Flux`
- 集合 / Map：`List<T>` → array，`Map<K,V>` → `additionalProperties`
- 枚举 → `type: string` + `enum`
- 文件类型（`MultipartFile`、`File` 等）→ `format: binary` + `multipart/form-data`
- Jackson：`@JsonProperty` 改名、`@JsonIgnore` 忽略
- 校验注解：`@NotNull` / `@NotBlank` / `@NotEmpty` / `@NonNull` → `required`
- Swagger：`@Schema` / `@ApiModelProperty` → 字段描述
- Javadoc 作为描述与字段说明
- `@Hidden` / `@Operation(hidden = true)` 的接口与字段不生成
- 时间类型：`LocalDate` → `format: date`，`LocalDateTime` → `format: date-time`
- 循环引用保护（`MAX_DEPTH = 10`，先占位再填充）
- 索引不完整时按简单名兜底（`ResponseEntity<List<User>>` 仍能解包成数组，且 `CommonResult<List<A>>` 与 `CommonResult<List<B>>` 不会合并成同一个组件）
- 父类字段一并生成（`RegisterBody extends LoginBody`），泛型参数沿继承链代入
- GET / DELETE 上的 POJO 参数按 Spring 规则展开为 query 参数
- `HttpServletRequest` / `HttpServletResponse` / `Model` / `Principal` 等容器注入参数不进契约
- `void` 返回值不生成响应体，只保留状态码描述
- 路径模板里的 `{id}` 若没有对应参数，自动补一个必填的 path 参数；同一个方法同时映射 `"/"` 与 `"/{id}"` 时，多条路由各自只保留自己模板里的参数

---

## 上传参数

上传时会带上 `moduleId`，接口落在该模块的「接口」，数据模型落在该模块的「数据模型」，不需要再手填目录 ID。其余可配置：覆盖策略（`OVERWRITE_EXISTING` / `AUTO_MERGE` / `KEEP_EXISTING` / `CREATE_NEW`）、是否携带 BasePath、接口变更后是否更新目录。

接口：`POST /v1/projects/{projectId}/import-openapi?locale=zh-CN`，必需请求头 `X-Apifox-Api-Version: 2024-03-28`。

---

## 项目结构

```
src/main/java/com/jerry/code2apifox/
├── action/       两个入口 Action
├── apifox/       Apifox 上传客户端
├── model/        PSI 注解读取、Javadoc 读取、Schema 生成
├── openapi/      OpenAPI 3.0.1 渲染
├── scanner/      Controller 扫描
├── settings/     持久化设置、规则合并、扩展点
├── ui/           结果弹窗、规则编辑
└── util/         零依赖 JSON 序列化
```

---

## 测试

```bash
export GRADLE_USER_HOME="$PWD/.gradle-home"
./gradlew test
```

### 扫一个真实工程看看

测试里带一个通用入口，可以把扫描器跑在任意源码目录上（不在本仓库内也可以），用来验证某个框架下的解析结果：

```bash
export GRADLE_USER_HOME="$PWD/.gradle-home"
./gradlew test --tests '*ExternalSourcesScanTest*' \
  -Dcode2apifox.scan.dir=/path/to/project \
  -Dcode2apifox.scan.packages=com.acme.api,com.acme \
  -Dcode2apifox.scan.reference=/path/to/project/openapi.json
```

| 参数 | 作用 |
|---|---|
| `code2apifox.scan.dir` | 必填，源码目录；不填则跳过该测试 |
| `code2apifox.scan.packages` | 要遍历的根包，逗号分隔；不填则自动取源码里的顶级包 |
| `code2apifox.scan.reference` | 可选，工程自己的 OpenAPI 文件，给出后打印差异（missing / extra） |
| `code2apifox.scan.rule` | 可选，可重复，格式 `注解=路径属性`，等价于设置里的「路由」规则 |
| `code2apifox.scan.override` | 可选，可重复，格式 `类名=/前缀`，等价于「URL 前缀」里的兜底项 |

结果写到 `build/reports/external-scan.json`，可直接拿去导入 Apifox。仓库本身不含任何具体工程的信息。

### 用例

89 个用例：JSON 读写、Apifox 元数据（团队/项目/模块）映射、Apifox 请求体构造、PSI 端到端扫描（含自定义注解、规则覆盖、类级路径前缀拼接、接口与父类继承、接口/实现跨模块前缀补全、multipart 上传、泛型解包、operationId 去重）、插件服务与扩展点注册、设置页与规则编辑器的构建/回填、动作注册与菜单归属、无选中时的目录回退、URL 前缀与 BasePath 的解析、中文老项目的字段继承与 query 展开，以及针对真实工程的全量扫描对照（真机跑过多套真实工程：最大的一套 2472 个类 / 328 个接口）。

---

## 常见问题

**右键 / Tools 菜单里执行「生成 OpenAPI 文档」没反应**

按顺序排查：

1. 先跑 **检查扫描环境**，看「识别到的接口数」是 0 还是大于 0。
2. 若为 0，看「类总数」是否为 0——为 0 说明选错了目录（例如选到了 `build/` 或资源目录），或者 PSI 目录解析失败。
3. 若类总数大于 0 但接口数为 0：默认要求类上有 `@RestController` / `@Controller`，方法上要有路由注解。JAX-RS 的 `@Path` 资源类可以关掉「要求控制器注解」开关，或用自定义注解规则声明类级路由。
4. 如果用的是自研注解，在 `自定义注解` 标签页补一条 `route` 规则。
5. 项目索引未建好时注解可能只暴露简名，插件已按源码中的简名兜底匹配；仍不行可 `File → Reload All from Disk` 后重试。

动作的可用性不再依赖选中项：菜单项始终可见，未解析到目录时会直接给出提示，不会静默返回。

**`Could not initialize native services. Failed to load native library 'libnative-platform.dylib'`**

Gradle 在本机 `~/.gradle` 下初始化原生服务失败，把 `GRADLE_USER_HOME` 指向工作区目录即可：

```bash
export GRADLE_USER_HOME="$PWD/.gradle-home"
```

**JUnit Vintage 初始化失败**

平台测试框架会带入 JUnit 6 的 vintage engine。本项目的测试全部是 JUnit 5 + `BasePlatformTestCase`，已通过锁定 `junit-jupiter:6.1.3` 与 `junit-platform-launcher:6.1.3` 解决。

**Gradle 发行包下载失败**

`gradle/wrapper/gradle-wrapper.properties` 已指向腾讯云镜像。若镜像不可用，改回 `services.gradle.org` 或使用本地安装的 Gradle 9.x。
