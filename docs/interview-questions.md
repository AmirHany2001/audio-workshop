# Interview Questions

Personal revision file. Not part of the project code. Only things I ask to add are added here.

Each question is in English, with an English answer I can say in an interview. The Arabic part is a short note for understanding, kept separate so the two languages do not mix.

---

## Rule to remember

Use `@ConfigurationProperties`. Do not use `@Value`.

- It groups related settings in one class.
- Each value is type-checked.
- With `@Validated`, the app fails at startup with a clear message if a setting is missing or wrong.
- `@Value` scatters settings across the code, with no grouped validation.

**ملاحظة:** بنستخدم الأولى عشان الإعدادات تبقى في مكان واحد، والتطبيق يرفض يشتغل لو إعداد ناقص.

---

## Q1. What does spring-boot-starter-parent do?

**Answer:**
It is the parent of the Maven `pom.xml`. It does three things:

1. **Dependency management.** It sets compatible versions for hundreds of libraries, so I do not write version numbers in my dependencies.
2. **Sensible build defaults.** It sets the Java version, the file encoding, and the plugin configuration, mainly the Spring Boot Maven plugin that builds the runnable jar.
3. **Resource filtering.** It handles the `application*.yml` files.

**ملاحظة:** الـ parent بيدّي نسخ متوافقة للمكتبات كلها، فمش بتكتب أرقام النسخ بنفسك.

---

## Q2. What is the difference between @WebMvcTest and @SpringBootTest?

**Answer:**

- `@SpringBootTest` starts the whole application: all beans and the database. It is slow. Use it for integration tests.
- `@WebMvcTest` starts only the web layer: controllers, filters, and JSON conversion. I use `MockMvc` to send requests. Services and repositories are not loaded, so I replace them with `@MockitoBean`. It is fast. Use it to test one controller alone.

**ملاحظة:** الأول بيشغّل كل حاجة وبطيء. التاني بيشغّل طبقة الويب بس وسريع.

---

## Q3. Why return a record instead of a Map or a String?

**Answer:**

- **The response shape is clear in the code.** Fields and types are known, and the compiler catches mistakes. With a `Map`, mistakes appear only at runtime.
- **A record is immutable** and needs no extra code (no getters, constructor, or equals to write).
- **It becomes JSON in the same shape**, and it is easy to document and test.
- A `String` returns plain text, not JSON. A `Map` has no defined type.

**ملاحظة:** الـ record بيحدد شكل الرد بوضوح، والغلط يظهر وقت الكتابة مش وقت التشغيل.

---

## Q4. What happens if a required property is missing with @ConfigurationProperties and @Validated?

**Answer:**
The application fails at startup with a binding exception. The message names the property and the broken rule. So the problem is found before any user reaches it (fail fast).

Pitfall: `@Min` ignores `null`. If the field is `Integer`, a missing value is `null` and passes `@Min`. Add `@NotNull`, or use the primitive `int` (missing becomes 0 and fails `@Min(1)`).

**ملاحظة:** التطبيق مش بيشتغل أصلاً لو الإعداد ناقص، والرسالة بتقول أنهي إعداد. وانتبه لـ `null` مع `Integer`.

---

## Q5. Why do we need a properties class like AppProperties?

**Answer:**
It turns text settings from `application.yml` or environment variables into a typed object. Spring binds `app.max-clips: 10` into `AppProperties(maxClips=10)` and converts the text to `int`. Services get it by constructor injection.

Benefits:
- One place for all `app.*` settings.
- Typed values, no manual parsing.
- Validation once, at startup.
- Easy to test: `new AppProperties(5)` works without starting Spring.

**ملاحظة:** الكلاس ده بيمثّل إعدادات التطبيق ككائن له نوع، بدل ما كل جزء يقرأ الملف بنفسه.

---

## Q6. Why is @Validated needed together with @ConfigurationProperties?

**Answer:**
They do different jobs:

| Annotation | Job |
|---|---|
| `@ConfigurationProperties` | Loads values from config into the class |
| `@Validated` | Turns on checking of the constraint annotations |
| `@Min`, `@NotNull`, ... | The rules themselves |

Without `@Validated`, the rules are ignored and the app starts with an invalid value. `@Value` injects one value into one field, so rules are not grouped in one place.

**ملاحظة:** الأول بيحمّل، التاني بيفعّل الفحص، والتالت هو القواعد.

---

# Docker and Docker Compose

## What problem does Docker solve?

Without Docker, each developer installs PostgreSQL, a mail server, and storage by hand on their own machine. Versions differ, setup breaks, and the classic problem appears: "it works on my machine".

Docker packages a program with everything it needs into an **image**. A **container** is a running copy of that image, isolated from the host. It starts in seconds and can be deleted and recreated easily. Containers share the host OS kernel, so they are lighter than virtual machines.

Docker Compose describes many containers in one `docker-compose.yml` file. One command (`docker compose up`) starts them all.

Key terms:

| Term | Meaning |
|---|---|
| Image | Read-only template of a program with its dependencies (for example `postgres:17`) |
| Container | A running instance of an image, isolated from the host |
| Volume | A persistent folder for a container's data, so data survives restarts |
| Port mapping | `5432:5432` forwards a host port to a container port |
| Healthcheck | A command the container runs regularly to prove it is healthy |

**ملاحظة:** Docker بيحل مشكلة "بيشتغل عندي بس". الـ image قالب، والـ container نسخة شغّالة منه، والـ Compose بيشغّل كذا container بأمر واحد.

In this project, Compose runs: postgres (database), minio (local replacement for Cloudflare R2, S3 protocol), mailpit (fake mail server that shows emails in a web page).

---

## Q7. What is the difference between an image and a container?

**Answer:**
An image is a read-only template that contains a program and its dependencies. A container is a running instance of an image. Many containers can run from one image. Deleting a container does not delete the image.

**ملاحظة:** الـ image قالب ثابت، والـ container نسخة شغّالة منه.

---

## Q8. Why use a connection pool?

**Answer:**
Opening a database connection is slow (network, authentication). A pool opens a limited number of connections once and reuses them for requests. This is faster and protects the database from too many connections. Spring Boot uses HikariCP by default (default size 10). The pool size must stay within the database limits, which matters on a free host like Neon.

**ملاحظة:** فتح اتصال جديد مع كل طلب بطيء، فبنفتح عدد محدود ونعيد استخدامه.

---

## Q9. What is the difference between liveness and readiness?

**Answer:**
- **Liveness:** is the application process alive? If not, the platform restarts it.
- **Readiness:** is the application ready to receive traffic (for example the database is reachable)? If not, the platform stops sending requests to it but does not restart it.

**ملاحظة:** الأولى بتسأل "التطبيق حي؟" والتانية "جاهز يستقبل طلبات؟".

---

## Q10. Why is a volume important for a database container?

**Answer:**
A container's own filesystem is deleted when the container is removed. A volume stores data outside the container, so the database keeps its data after restart or recreation. Without a volume, `docker compose down` deletes all data. With a named volume, data stays unless I delete the volume on purpose (`docker compose down -v`).

**ملاحظة:** من غير volume بياناتك بتضيع مع الـ container.

---

## Q11. Why should we not expose all Actuator endpoints in production?

**Answer:**
Many Actuator endpoints reveal secrets or control the application, and they are open to anyone unless protected:

- `/env` shows configuration and environment variables (may include passwords or keys).
- `/heapdump` downloads the application memory, which can contain secrets and user data.
- `/beans` and `/mappings` show the internal structure, which helps an attacker.
- `/loggers` can change log levels at runtime.
- `/shutdown`, if enabled, stops the application.

Rule: expose the minimum needed (least privilege). Here only `health`, with `show-details: never` so the response does not reveal internal service names and status.

**ملاحظة:** معظم endpoints الـ Actuator بتكشف أسرار أو بتتحكم في التطبيق، فنفتح `health` بس.

---

## Q12. Does `docker compose down` delete the data of a database container?

**Answer:**
No, not if the data is in a named volume. `docker compose down` removes the containers and the network, but not the named volumes. The data survives. It is deleted only with `docker compose down -v`. Without any volume, the data lives in the container filesystem and is lost when the container is removed.

**ملاحظة:** `down` بيمسح الـ containers بس، والـ volume بيفضل. `down -v` هو اللي بيمسحه.

---

# JPA, Flyway and Testcontainers

## Q13. What is the difference between JPA and Hibernate? What is ORM?

**Answer:**
ORM (Object-Relational Mapping) is the idea: map Java objects to database tables. JPA is the standard specification in Java for doing it. Hibernate is an implementation of that specification. It does the real work, such as writing the SQL. Spring Data JPA sits on top and generates repository code.

```
ORM  (the idea: map objects to tables)
 +-- JPA  (the standard specification in Java)
      +-- Hibernate  (a library that implements JPA)
           +-- Spring Data JPA  (generates repositories on top)
```

JPA is not only annotations. The specification defines four parts:

| Part | Example |
|---|---|
| Annotations | `@Entity`, `@Id`, `@Column`, `@Table` |
| Interfaces to work with data | `EntityManager` (save, find, delete objects) |
| A query language | JPQL: like SQL, but on class names, not table names |
| Rules | How transactions, lazy loading, and relations behave |

Hibernate reads the annotations, provides the `EntityManager`, understands JPQL, and sends the real SQL to the database. Another implementation (for example EclipseLink) could replace it without changing code written against the standard.

**ملاحظة:** ORM فكرة، وJPA مواصفة قياسية ليها (annotations وinterfaces ولغة استعلام وقواعد)، وHibernate مكتبة بتنفّذها.

---

## Q14. Why use Flyway instead of `ddl-auto=update`?

**Answer:**
`ddl-auto=update` lets Hibernate change the schema by itself. It keeps no history, cannot do complex changes safely, can change things unnoticed, and does not create my CHECK constraints and indexes the way I designed them. Flyway runs versioned SQL files (`V1__...sql`) in order, records which ones ran, and applies the same schema on every machine. The schema change is reviewed in git like code.

**ملاحظة:** Flyway بيطبّق ملفات SQL مرقّمة ويسجّل اللي اتنفّذ، فالجداول واحدة في كل مكان.

---

## Q15. What does `ddl-auto=validate` do?

**Answer:**
At startup Hibernate compares the entities with the real database schema. It does not change anything. If a column is missing or has the wrong type, the application fails to start with a clear error. It catches a mismatch between code and schema before any request arrives (fail fast).

**ملاحظة:** بيقارن الـ entity بالجدول، ولو مش متطابقين التطبيق يرفض يبدأ.

---

## Q16. Why must we never edit a migration that already ran?

**Answer:**
Flyway stores a checksum of every applied migration. If the file changes, the checksum differs and Flyway refuses to start (validation error). Other environments (a teammate, production) already ran the old version, so editing it would make the schemas differ. Any new change goes in a new migration file (V2, V3, ...).

**ملاحظة:** أي تغيير جديد بيتعمل في ملف migration جديد، مش بتعديل القديم.

---

## Q17. Why can a JPA entity not be a Java record?

**Answer:**
Hibernate needs a no-argument constructor, mutable fields (it sets values after loading and tracks changes), and the ability to create proxy subclasses for lazy loading. A record is final, immutable, and has no no-arg constructor, so it does not fit. Records are good for DTOs and responses.

**ملاحظة:** الـ entity لازم يتغير ويكون له constructor فاضي، والـ record ثابت.

---

## Q18. Why use Testcontainers instead of an in-memory database like H2?

**Answer:**
H2 behaves differently from PostgreSQL (SQL dialect, types, constraints, functions like `lower()` indexes, `FOR UPDATE SKIP LOCKED`). Tests can pass on H2 and fail in production. Testcontainers starts a real PostgreSQL container for the test run, applies the real migrations, and removes it afterwards, so tests run against the same database as production. The cost is that tests need Docker and start a bit slower.

**ملاحظة:** بنختبر على postgres حقيقي عشان نتجنب فروق H2 عن الإنتاج.

---

# Cookies, CORS and Reverse Proxy

## Q19. Why store the refresh token in an HttpOnly cookie and not in localStorage?

**Answer:**
`localStorage` can be read by any JavaScript on the page. If an attacker injects a script (XSS), the script can read and steal the token. A cookie with the `HttpOnly` flag cannot be read by JavaScript at all. The browser stores it and sends it automatically with requests to the same site. `HttpOnly` stops JavaScript from reading the cookie; it does not stop the browser from sending it. Add `Secure` (HTTPS only) and a narrow `Path` to limit where it is sent. The trade-off: automatic sending creates CSRF risk, which `SameSite` and a required custom header reduce.

**ملاحظة:** الـ HttpOnly بيمنع كود JavaScript من قراءة الـ cookie، فسرقتها بـ XSS أصعب.

---

## Q20. What is the difference between SameSite Lax, None and Strict?

**Answer:**
- **Strict:** the cookie is sent only for requests that start from the same site. Not even when the user clicks a link from another site.
- **Lax:** like Strict, but also sent on top-level navigation with a safe method (clicking a link, GET). Not sent on cross-site POST, images, or fetch calls. This is the browser default.
- **None:** sent on all cross-site requests. It requires `Secure`, and browsers increasingly block third-party cookies.

**ملاحظة:** Strict أشد حاجة، Lax وسط ومناسب لتسجيل الدخول، None بيسمح بكل حاجة.

---

## Q21. What is an origin? What is the difference between CORS and CSRF?

**Answer:**
An origin is protocol + domain + port (`https://app.vercel.app:443`). If any part differs, it is a different origin.

- **CORS** (Cross-Origin Resource Sharing) is a browser rule. By default, a page from one origin cannot read responses from another origin. The server uses CORS headers to say which origins may. It protects the user's data from being read by other sites. It is enforced by the browser, not the server.
- **CSRF** (Cross-Site Request Forgery) is an attack. A malicious site makes the user's browser send a request to my site, and the browser attaches the user's cookies. The attacker does not read the cookie. The goal is to make the server perform an action as the user. Defenses: `SameSite` cookies, a required custom header, CSRF tokens. Reading cookies or page data is a different attack, XSS (injected script).

Origin is not the same as site. An origin is protocol + full domain + port. A site is the protocol + the registrable domain only. `app.example.com` and `api.example.com` are different origins (so CORS applies) but the same site (so `SameSite` cookies are not blocked). `SameSite` and third-party cookie rules look at the site, not the origin.

What is a registrable domain? It is the part of a domain name that you can register (buy) from a domain registrar. It is the public suffix plus one more label. In `app.example.com` the public suffix is `.com`, the registrable domain is `example.com`, and `app` is a subdomain you create freely. So `app.example.com` and `api.example.com` share the registrable domain `example.com`: same site, different origins.

Careful with hosting suffixes. The browser's Public Suffix List treats suffixes such as `vercel.app` and `github.io` like `.com`. So `a.vercel.app` and `b.vercel.app` are different sites, even though both are on Vercel. This stops one tenant from setting cookies for another.

| | Example A | Example B |
|---|---|---|
| Domains | `app.example.com`, `api.example.com` | `audio.vercel.app`, `api.example.com` |
| Origin | different | different |
| Site | same (`example.com`) | different |

CORS does not stop a request from being sent. It controls who can read the response. So CORS alone is not a CSRF defense.

**ملاحظة:** CORS قاعدة في المتصفح بتحدد مين يقرا الرد. CSRF هجوم بيخلي متصفحك ينفّذ عملية باسمك والـ cookie بتتبعت تلقائياً (المهاجم مش بيقراها). الـ site هو الدومين المسجّل (زي example.com) والـ origin هو الدومين كله مع البروتوكول والبورت.

---

## Q22. Why use a rewrite or reverse proxy between the frontend and the API?

**Answer:**
If the frontend and the API are on different sites (for example `audio.vercel.app` and `api.example.com`), the API's cookie is third-party for the page in the address bar, and browsers block or restrict it (especially Safari and Firefox). A rewrite (for example on Vercel) forwards `/api/**` to the real API. The browser sees only one site, so the cookie is first-party and works with `SameSite=Lax`. It also removes most CORS needs.

Costs: an extra hop, request size and time limits on the proxy (Vercel limits body size, so large uploads go directly to the API), and the API sees the proxy as the client. Fix: `X-Forwarded-For` and `X-Forwarded-Proto` headers with `server.forward-headers-strategy=framework`, and only trust them from the known proxy.

**ملاحظة:** الـ rewrite بيخلي المتصفح يشوف موقع واحد، فالـ cookie تبقى first-party وتشتغل.

---

# Project structure

## Q23. What is the difference between package-by-layer and package-by-feature?

**Answer:**
Package-by-layer groups classes by technical type: `controller/`, `service/`, `repository/`, `entity/`. Package-by-feature groups them by business feature: `user/`, `clip/`, `auth/`, each containing its own controller, service, repository and entity.

By-feature keeps the code that changes together in one place, makes feature boundaries visible, and allows package-private classes (a controller or service that nothing outside the feature can use). By-layer is the most common in tutorials and is simple for small projects, but in a big project each layer folder gets many unrelated files, and every class must be `public` so other layers can see it.

In practice many projects mix them: by-feature at the top, layers inside each feature (`web`, `application`, `domain`, `infra`), and a small shared package (`config/`) for cross-cutting code. This project does that.

**ملاحظة:** by-layer = مجلد لكل نوع كلاس. by-feature = مجلد لكل ميزة وجواه كل أنواعها. إحنا بنستخدم by-feature، وبنقسم جوه كل ميزة لطبقات لما تكبر.

---

# Docker image and memory

## Q24. Why use a multi-stage Docker build?

**Answer:**
The first stage has the full JDK and Maven and builds the `.jar`. The second stage starts from a small JRE image and copies only the `.jar` (plus runtime tools such as FFmpeg). The final image does not contain Maven, the source code or the build cache, so it is smaller, starts to pull faster, and has a smaller attack surface (fewer packages that can have vulnerabilities).

**ملاحظة:** مرحلة بناء (JDK + Maven) ومرحلة تشغيل (JRE بس). الـ image النهائي أصغر وأأمن.

## Q25. Why set `MaxRAMPercentage` instead of leaving the JVM defaults?

**Answer:**
The JVM heap holds only Java objects. A container also needs memory for things outside the heap: metaspace, thread stacks, the JIT compiler, native buffers, and any child process (here FFmpeg). With the default (heap up to 25% of the container memory) the heap may be too small for the application. If we set it too high, the total (heap + non-heap + child processes) goes over the container limit and the kernel kills the process (OOM kill) without a Java error. `MaxRAMPercentage=60` leaves about 40% for everything else. `ExitOnOutOfMemoryError` makes the JVM stop on a real `OutOfMemoryError`, so the platform restarts it instead of leaving a half-broken process.

**ملاحظة:** الـ heap مش كل الذاكرة. لازم نسيب مكان للـ JVM نفسه وللعمليات الفرعية زي FFmpeg، وإلا الـ container يتقتل من غير رسالة واضحة.

## Q26. FFmpeg runs as a separate process. Why does that matter for memory?

**Answer:**
A child process is not part of the JVM heap, so `-Xmx` or `MaxRAMPercentage` do not limit it. But it runs in the same container, so its memory counts against the same limit as the JVM. If FFmpeg and the JVM together pass the container limit, the kernel's OOM killer may kill either one (usually the biggest, which is often the JVM). So we must measure the whole container (cgroup memory), not only the heap, and also protect the app: one job at a time, a timeout, and kill the whole process tree.

**ملاحظة:** FFmpeg بياخد من نفس الـ 512 MB بتاعة الـ container. حد الـ heap مبيحميهوش، فلازم نقيس الـ container كله.

## Q27. What is the difference between JVM, JRE and JDK? What is a `.jar`?

**Answer:**
- **JVM** (Java Virtual Machine): the program that runs Java bytecode. It loads classes, manages memory (heap, garbage collection) and compiles hot code to machine code (JIT). It is why the same bytecode runs on Windows, Linux and macOS.
- **JRE** (Java Runtime Environment): what you need to *run* Java programs: the JVM plus the standard class library (`java.util`, `java.io`, ...).
- **JDK** (Java Development Kit): what you need to *build* Java programs: the JRE plus development tools (`javac` compiler, `jar`, `jlink`, debugger tools).

Relation: JDK contains JRE, JRE contains JVM. This is why our Docker build stage uses a JDK image (it compiles) and the run stage uses a JRE image (it only runs). Note: since Java 9 many distributions ship only a JDK or a custom runtime, but the JDK/JRE image split still exists in Docker.

A **`.jar`** (Java ARCHive) is a ZIP file with compiled classes (`.class` bytecode), resources (`application.yml`, migrations) and a `META-INF/MANIFEST.MF`. Maven creates it in `target/` during `package`. Spring Boot builds an **executable "fat" jar**: it also contains all dependency jars (in `BOOT-INF/lib`) and a launcher, so `java -jar app.jar` starts the whole application, with embedded Tomcat, without installing anything else. The Dockerfile copies this single file into the final image.

**ملاحظة:** JDK = أدوات البناء + JRE. الـ JRE = JVM + المكتبات القياسية. الـ JVM هو اللي بيشغّل الـ bytecode. الـ `.jar` ملف zip فيه الكود المترجم، وفي Spring Boot بيبقى فيه كل المكتبات كمان فتشغّله بأمر واحد `java -jar`.

---

# Error handling and i18n

## Q28. Why should the frontend depend on the error `code` and not on the `message`?

**Answer:**
The `message` is text for humans. It is translated, can be reworded, and changes with the language. The `code` (for example `CLIP_NOT_FOUND`) is a stable contract: the frontend can switch on it (show a special screen, retry, redirect to login) and it never changes when someone fixes a typo or adds a language. Changing a code is a breaking API change; changing a message is not.

**ملاحظة:** الـ code ثابت للبرنامج، والـ message نص للإنسان وممكن يتغير أو يتترجم.

## Q29. Why keep messages in `messages.properties` files and not in the code?

**Answer:**
Messages in code mix text with logic, so every wording change or new language needs a code change and a rebuild. With message keys, the code only knows a key (`clip.notFound`); `MessageSource` picks the text from `messages.properties` (English, default) or `messages_ar.properties` by the request's locale. Translators edit files only, placeholders like `{0}` carry values, and a test can check that both files have the same keys.

**ملاحظة:** الكود بيعرف مفتاح بس، والنص في ملف لكل لغة. إضافة لغة جديدة = ملف جديد من غير تغيير كود.

## Q30. Why can `@RestControllerAdvice` not catch exceptions thrown by Spring Security filters?

**Answer:**
Filters run in the servlet container before the request reaches Spring MVC's `DispatcherServlet`. `@ControllerAdvice` is part of MVC and only handles exceptions thrown while MVC is processing a controller call. An exception from a security filter (no token, wrong token) never enters MVC. Spring Security handles it itself through `AuthenticationEntryPoint` (401) and `AccessDeniedHandler` (403), so we implement those two to write the same JSON envelope by hand.

**ملاحظة:** الـ filter بيشتغل قبل الـ DispatcherServlet، فالـ advice مبيشوفش أخطاءه.

## Q31. Why return a generic 500 and not the real exception message?

**Answer:**
Exception messages and stack traces expose internals: class names, SQL, file paths, library versions, sometimes data. That helps an attacker and confuses users. We log the full exception on the server with a `requestId`, and return only `INTERNAL_ERROR` plus that `requestId`. The user can quote the id and we find the log line.

**ملاحظة:** التفاصيل في الـ log بس، والمستخدم يشوف رسالة عامة ورقم تتبّع.

## Q32. How do you handle DTO validation errors, and how are they different from business-rule errors?

**Answer:**
Annotations such as `@NotBlank`, `@Email` and `@Size` on the request DTO are checked by Spring when the controller parameter has `@Valid`. If a check fails, Spring throws `MethodArgumentNotValidException` before the controller method runs, so there is no place for a `try/catch` and the error is handled in one `@RestControllerAdvice`. Differences from other errors: one request can have many errors, so the response has a `fieldErrors` list (field, code, translated message); the rejected value is never returned (it may be a password); and it is a client error with status 400. Parameters (`@RequestParam`, `@PathVariable`) throw a different exception (`HandlerMethodValidationException`), so the handler must cover both.

Business rules (invite code already used, email already registered) cannot be written as annotations because they need the database or the current state. The service checks them and throws `ApiException` with its own code and a status such as 409 or 422. Rule of thumb: shape of the data is validated on the DTO; meaning of the data is validated in the service.

**ملاحظة:** الـ DTO بيتفحص قبل ما الـ controller يشتغل فمفيش try/catch، ومن غير ما نرجّع القيمة المدخلة. قواعد العمل (كود مستخدم، إيميل مسجّل) في الـ service.

## Q33. Why extend `ResponseEntityExceptionHandler` instead of writing only our own `@ExceptionHandler` methods?

**Answer:**
Spring itself throws many exceptions (unreadable JSON, wrong HTTP method, unsupported media type, no route, request too large). `ResponseEntityExceptionHandler` already maps each one to the right status. By extending it and overriding one method (`handleExceptionInternal`) we keep those mappings but write our own body, so every error has the same JSON shape without listing each exception ourselves. A final `@ExceptionHandler(Exception.class)` catches anything unexpected and returns a generic 500.

**ملاحظة:** الكلاس ده بيغطي أخطاء Spring نفسها، وإحنا بنغيّر شكل الرد بس.

---

# Registration and passwords

## Q34. Why use BCrypt and not SHA-256 for passwords? What is a salt?

**Answer:**
SHA-256 and MD5 are designed to be fast, so an attacker who steals the database can test billions of guesses per second. BCrypt is deliberately slow and has a configurable cost factor, so each guess is expensive and the cost can be raised as hardware gets faster. A salt is a random value added to each password before hashing and stored inside the hash string. Two users with the same password get different hashes, and precomputed tables (rainbow tables) become useless. BCrypt only uses the first 72 bytes of the input, so longer passwords must be limited or rejected (and the limit is in bytes, not characters).

**ملاحظة:** SHA-256 سريع فالمهاجم يجرّب مليارات التخمينات. BCrypt بطيء عن قصد وفيه salt عشوائي لكل باسورد.

## Q35. How does `@Transactional` work? Why can it fail on a call from the same class? Which exceptions roll back?

**Answer:**
`@Transactional` does nothing by itself. Spring creates a **proxy**: a second object that wraps the real bean and has the same methods. Other beans receive the proxy, not the real object. When a method is called through the proxy, the proxy (1) opens a transaction, (2) calls the real method, (3) commits, or rolls back if the method threw. The real code is not copied; it stays in the real object.

**When the proxy is used (the transaction works):** a call from another bean, through the reference that Spring injected (for example `accountCreator.create(...)` inside `RegistrationService`), on a method that can be overridden (`public` or package-visible, not `private`, not `final`).

**When the proxy is skipped (the annotation is silently ignored):**
- **Self-invocation:** a method calls another method of the same class (`this.create()`). `this` is the real object, so the call never goes through the proxy.
- **`new`:** the object was created with `new` and not by Spring, so there is no proxy at all.
- **`private` or `final` methods:** the proxy works by overriding methods in a subclass, and it cannot override these.

No error is shown in any of these cases, so the problem is found late. The usual fix is to move the transactional method into another bean, as we did with `AccountCreator`.

**Rollback rule:** by default only unchecked exceptions (`RuntimeException` and `Error`) cause a rollback. A checked exception commits unless `rollbackFor` says otherwise.

**ملاحظة:** الـ proxy كائن تاني بيغلّف الأصلي. النداء من bean تاني (اللي Spring حقنه) بيعدّي عليه فالـ transaction بتشتغل. النداء من نفس الكلاس بـ `this`، أو كائن اتعمل بـ `new`، أو method من نوع `private` أو `final`، بيتخطاه فالـ annotation بتتجاهل من غير أي خطأ. الـ rollback افتراضياً للـ unchecked بس.

## Q36. Two people use the last use of an invite code at the same moment. How do you prevent a double use?

**Answer:**
A read-then-write in application code has a race: both requests read `used_count = 0` and both continue. Use one atomic conditional `UPDATE ... SET used_count = used_count + 1 WHERE code_hash = ? AND revoked_at IS NULL AND (expires_at IS NULL OR expires_at > now()) AND used_count < max_uses`. The database locks the row during the update, so the second request waits and then sees the new value. If the update changed 0 rows, the code is invalid, expired, revoked or used up, and the API returns one generic error for all causes. The `CHECK (used_count <= max_uses)` constraint is a second safety net.

**ملاحظة:** الفحص والزيادة في أمر UPDATE واحد، والداتابيز بتقفل الصف. لو رجّع 0 صفوف يبقى الكود مش صالح.

## Q37. Why check the email in code and also keep a unique constraint?

**Answer:**
The check in code (`existsByEmail`) gives a friendly early error and avoids useless work. But two concurrent requests with the same email can both pass the check. Only the unique index on `lower(email)` is atomic, so it is the real guarantee. We catch the resulting `DataIntegrityViolationException` and return the same response as the early check (a deliberately vague 422, so the API does not reveal that the email exists). Rule: the code check is for user experience, the constraint is for correctness.

**ملاحظة:** الفحص في الكود للتجربة الحلوة، والـ unique index هو اللي بيضمن فعلاً.

## Q38. What changes when you add `spring-boot-starter-security` with no configuration?

**Answer:**
Spring Boot auto-configures a default filter chain: every endpoint requires authentication, form login and HTTP Basic are enabled, a user named `user` gets a random password printed in the log at startup, CSRF protection is on (so POST requests without a token are rejected with 403), and security headers are added. To change it we define our own `SecurityFilterChain` bean, which replaces the default.

**ملاحظة:** من غير أي إعداد، كل الـ endpoints بتتقفل وبيطلع باسورد عشوائي في الـ log. بنعرّف SecurityFilterChain بتاعتنا عشان نغيّر ده.

---

# JWT and API security

## Q39. What is a JWT? Can anyone read what is inside? What stops someone from changing it?

**Answer:**
A JWT (JSON Web Token) is a string of three Base64URL parts separated by dots: `header.payload.signature`. The header names the algorithm, the payload holds the claims (for example `sub` the user id, `iat` issued-at, `exp` expiry, `iss` issuer, `aud` audience), and the signature is computed from the first two parts with a secret key. The payload is only encoded, not encrypted, so anyone who has the token can read it: never put secrets in it. The signature stops tampering: if one character of the header or payload changes, the signature no longer matches and the server rejects the token. The server must also check `exp`, `iss` and `aud`, and must fix the allowed algorithm itself (never trust the `alg` field, which allows the `alg=none` attack).

**ملاحظة:** الـ JWT مش مشفّر، أي حد يقراه. الحماية هي الـ signature اللي بتكشف أي تعديل.

## Q40. What is the difference between HS256 and RS256? When do you use each?

**Answer:**
HS256 is symmetric: one shared secret both signs and verifies. It is simple and fast, and fits when only one service verifies tokens, like our API. RS256 is asymmetric: a private key signs and a public key verifies. Use it when several services (or third parties) must verify tokens but must not be able to create them, because the public key can be shared safely. With HS256 every verifier could also forge tokens, so the secret must stay in as few places as possible.

**ملاحظة:** HS256 مفتاح واحد للتوقيع والفحص (مناسب لسيرفر واحد). RS256 مفتاح خاص للتوقيع وعام للفحص (مناسب لأكتر من خدمة).

## Q41. What does stateless authentication mean? How do you revoke a JWT before it expires?

**Answer:**
Stateless means the server keeps no login session in memory or in a store; every request carries a token and the server verifies it on its own. Benefits: no session storage, easy to restart or scale. Cost: a signed token stays valid until `exp`, so the server cannot cancel it by itself. Options: keep access tokens short (for example 15 minutes) and use a refresh token that can be revoked; or keep some server state (a deny list, or loading the user row on each request and rejecting suspended users, which is what we do). Any design that can revoke a token needs some state on the server, so "fully stateless" and "instantly revocable" conflict.

**Our trade-off:** the access token lives 15 minutes, and on every protected request the security filter also loads the user row by id (one indexed query) and rejects the request with 401 if the account is not `ACTIVE`. The role is read from that row, not from the token, so a demotion applies at once too. We give up part of the "stateless" benefit on purpose: each request costs one small database query, and the database becomes part of every authenticated call. In return, suspending or deleting a user takes effect immediately instead of after up to 15 minutes. The alternative is to accept the delay (a pure stateless token, a weaker point we chose not to accept). For a small private app the extra query is cheap; for a very large system people use a short deny list or a cache in front of the lookup.

**ملاحظة:** الـ stateless يعني السيرفر مش بيحفظ جلسة. الإلغاء الفوري محتاج حالة على السيرفر، فبنقصّر عمر التذكرة ونفحص حالة المستخدم.

**ملاحظة عن التنازل:** إحنا كسرنا جزء من فكرة الـ stateless عن قصد: كل طلب محمي بيعمل استعلام واحد صغير على الداتابيز يجيب المستخدم. الثمن استعلام زيادة، والمقابل إن إيقاف الحساب أو تغيير الدور يسري فوراً بدل ما يستنى لحد 15 دقيقة.

## Q42. What is the difference between 401 and 403?

**Answer:**
401 Unauthorized really means "unauthenticated": the server does not know who you are (no token, invalid or expired token). The client should authenticate. 403 Forbidden means the server knows who you are but you are not allowed to do this (for example a normal user calling an admin route). Logging in again will not fix a 403. For ownership checks we sometimes return 404 instead of 403, so we do not reveal that another user's resource exists.

**ملاحظة:** 401 = السيرفر مش عارف إنت مين. 403 = عارفك بس ممنوع.

## Q43. How does Spring's `SecurityContext` work, and why is it stored in a `ThreadLocal`?

**Answer:**
After a filter authenticates the request, it stores an `Authentication` object (here with our `AuthUser`) in the `SecurityContext`, which `SecurityContextHolder` keeps in a `ThreadLocal`. A servlet container handles one request on one thread from start to finish, so a `ThreadLocal` gives every request its own private copy without passing it through every method, and controllers or services can read the current user. The context must be cleared when the request ends, because threads are reused by the pool; otherwise the next request on that thread would see the previous user. Consequence: work moved to another thread (`@Async`, executors) does not see the context unless it is propagated explicitly.

**ملاحظة:** كل طلب شغّال على thread واحد، فالـ ThreadLocal بيدّي كل طلب نسخته. لازم تتمسح في الآخر، والـ threads التانية (async) مش بتشوفها.

## Q44. What is "default deny" in a security configuration, and why end the rules with `anyRequest().denyAll()`?

**Answer:**
Default deny means that everything not explicitly allowed is refused. The rules list the public endpoints and the ones that need a login, and the last rule denies every other request. The reason: mistakes will happen. If a developer adds a new endpoint and forgets to protect it, with default deny it is closed (the mistake is noticed because the feature does not work), while with default allow it is silently open to everyone. A test that calls an unlisted path with a valid token and expects 403 keeps this rule from being removed by accident.

**ملاحظة:** أي مسار مش مكتوب صراحة بيتقفل. لو نسينا نحمي endpoint جديد، يتقفل بدل ما يتفتح بالغلط.

## Q45. Why must login give the same error for an unknown email and a wrong password?

**Answer:**
Different answers let an attacker find out which emails have accounts (user enumeration), and then focus password guessing or phishing on them. So unknown email, wrong password and an account without a password (Google-only) all return the same 401 `INVALID_CREDENTIALS` with the same body. The answer "account suspended" is given only after the password is correct, so it cannot be used to discover accounts either. The response time must also be similar (hashing a dummy password when the email is unknown), otherwise the timing reveals the difference.

**ملاحظة:** نفس الرد في كل حالات الفشل عشان محدش يعرف أنهي إيميل عليه حساب. حالة "الحساب موقوف" بتظهر بس بعد ما الباسورد يطلع صح.

## Q46. Why is the JWT filter created with `new` inside the security config and not declared as a `@Component`?

**Answer:**
Spring Boot automatically registers every bean that is a servlet `Filter` in the servlet container's own filter chain. If the JWT filter were also a bean, it would run once there (outside Spring Security's chain and before the security context is set up) and again inside the security chain. Creating it with `new` and adding it with `addFilterBefore(...)` makes it part of the security chain only. (`OncePerRequestFilter` stops a second execution on the same request, but the first run in the wrong place can still cause surprises.)

**ملاحظة:** أي Filter متعرّف كـ bean بيتسجّل لوحده في الـ container. فعملنا الفلتر بـ new عشان يشتغل جوه سلسلة الأمان بس.

## Q47. Why must the JWT signing secret differ per environment, and why should the app refuse to start without it?

**Answer:**
Anyone who knows the signing secret can create valid tokens for any user, including an admin. A development secret lives on laptops and in `.env` files, so reusing it in production would let any developer's copy forge production tokens. Each environment gets its own random secret, stored only in that environment (a `.env` file ignored by git, or the host's environment variables), never in the repository. The app validates it at startup (at least 32 bytes for HS256) and refuses to start if it is missing or short: failing fast is better than running with a weak or empty key. Changing the secret invalidates all issued tokens, so rotation logs everyone out.

**ملاحظة:** السر بيسمح بتزوير أي تذكرة، فكل بيئة ليها سر خاص بيها ومبيتحطش في الـ git. والتطبيق بيرفض يشتغل لو السر ناقص أو قصير.

---

# Refresh tokens and cookies

## Q48. How do rotating refresh tokens work, and what happens if one is stolen?

**Answer:**
The access token is short-lived (for example 15 minutes) so a stolen one is useful only briefly. A long-lived refresh token (for example 14 days) is used to get a new access token. With rotation, every use of a refresh token returns a new refresh token and invalidates the old one. All tokens issued from one login share a `family_id`. If a token that was already used is presented again, the server concludes that two parties hold copies (the owner and a thief), revokes the whole family so both are logged out, and answers 401. The owner logs in again, and the thief is locked out. A short grace window (about 10 seconds) after a rotation avoids false alarms when two browser tabs refresh at the same time. The weak spot: if the thief uses the token first, the owner is the one who triggers the revoke, so the detection works but only after the first misuse.

**ملاحظة:** كل استخدام بيدّي تذكرة جديدة ويبطّل القديمة. لو تذكرة قديمة اتستخدمت تاني، العيلة كلها بتتلغي والاتنين بيتطردوا.

## Q49. Why store only the hash of a refresh token, and why is SHA-256 enough here but not for passwords?

**Answer:**
If the database leaks, stored hashes cannot be used as tokens, so an attacker gets nothing usable. For passwords we use slow hashes (BCrypt) because passwords are short and predictable, so an attacker can test billions of guesses, and slowness makes each guess expensive. A refresh token is 32 random bytes (256 bits): there is nothing to guess, so a fast hash like SHA-256 is enough, and it is deterministic, so we can look the token up by its hash with a unique index (BCrypt gives a different hash each time because of the salt, so it cannot be looked up this way).

**ملاحظة:** التذكرة عشوائية وطويلة فمفيش حاجة تتخمّن، فـ SHA-256 كفاية. وهو كمان بيدّي نفس الناتج دايماً فنقدر نبحث بيه، عكس BCrypt.

## Q50. Why can a revoke be lost when you throw an exception, and how do you avoid it?

**Answer:**
`@Transactional` rolls back when a `RuntimeException` leaves the method. In the reuse-detection flow we revoke the token family and then want to answer 401. If the 401 is produced by throwing an exception from the same transactional method, the transaction rolls back and the revoke is undone, so the thief keeps working. Fixes: (1) return a result object (`Rotated` or `Rejected`) from the transactional method so it commits normally, and let the caller (outside the transaction) turn `Rejected` into a 401; (2) run the revoke in a separate transaction with `REQUIRES_NEW`; (3) use `noRollbackFor` for that exception. We use the result object because it is the most explicit.

**ملاحظة:** رمي exception بيعمل rollback لكل حاجة، ومنها الإلغاء. فبنرجّع نتيجة بدل ما نرمي، والـ controller هو اللي يرد 401 بعد ما الـ transaction تتحفظ.

## Q51. What is the difference between pessimistic and optimistic locking?

**Answer:**
Pessimistic locking assumes conflicts are likely: it locks the row when reading (`SELECT ... FOR UPDATE`), and other transactions that want the same row wait until the first one ends. It is simple and safe for short operations on hot rows, such as rotating one refresh token, but it holds a lock and a connection while waiting. Optimistic locking assumes conflicts are rare: nothing is locked, each row has a `@Version` number, and an update succeeds only if the version is unchanged; otherwise it fails (`OptimisticLockingFailureException`) and the caller retries or reports a conflict. It scales better and cannot deadlock, but conflicting work is lost and repeated.

**ملاحظة:** المتشائم بيقفل الصف ويخلّي التاني يستنى. المتفائل مبيقفلش، وبيفحص رقم النسخة وقت الحفظ، ولو اتغيّر بيفشل.

## Q52. What does a custom header such as `X-Requested-With` add against CSRF? What is a CORS preflight?

**Answer:**
A cookie is sent automatically by the browser, so another website could make the browser call our refresh endpoint. `SameSite` blocks most of that. A required custom header adds a second layer: an HTML form or an `<img>` cannot add custom headers, and when JavaScript from another origin adds one with `fetch`, the browser first sends a preflight request (an `OPTIONS` request that asks the server "may this origin send this header and method?"). Our CORS allowlist answers no for unknown origins, so the real request is never sent. Requests from our own frontend are same-origin (through the rewrite) and need no preflight. The header value itself is not secret; what protects us is that the browser enforces the preflight.

**ملاحظة:** الـ form مش بيقدر يضيف header مخصص، والـ fetch من موقع تاني بيعمل preflight والـ CORS عندنا بيرفضه. القيمة نفسها مش سر.

---

# Brute-force protection

## Q53. Why lock an account after failed logins, and how can the lockout itself be abused?

**Answer:**
Without a limit, an attacker can try millions of passwords against one account. A lockout (for example 5 failures, then 15 minutes) makes online guessing impractical, because each lock allows only a handful of guesses. The cost: lockout can be turned into a weapon (denial of service against one user). An attacker who knows a victim's email can fail 5 times on purpose, every 15 minutes, and keep the victim out. We reduce this with a short lock, an automatic unlock (no admin needed), a per-IP rate limiter so one source cannot do it at scale, and by clearing the counter after a successful login or password reset. Some systems use a growing delay instead of a hard lock; the trade-off is the same.

**ملاحظة:** القفل بيمنع التخمين، بس حد ممكن يقفل حساب غيره عمداً. عشان كده القفل قصير وبيتفك لوحده.

## Q54. How do you count failed attempts correctly when requests arrive at the same time, and when the answer is an error?

**Answer:**
Two problems. (1) Lost update: if the code reads the counter (4), adds one in Java and writes 5, two simultaneous requests both read 4 and both write 5, so one attempt is lost and the attacker gets extra guesses. The fix is an atomic statement, `UPDATE users SET failed_login_count = failed_login_count + 1 ...`, where the database does the arithmetic under a row lock. The lock time can be set in the same statement with a `CASE`. (2) Rollback: the response to a wrong password is an error (401). If the counter was incremented inside a transaction that is rolled back by the exception, the increment disappears and the attacker never gets locked (the same trap as Q50). The fix is to run the increment in its own small transaction that commits before we throw, which is what happens when the calling service is not `@Transactional` and the repository method is.

**ملاحظة:** الزيادة لازم تتعمل بـ UPDATE واحد atomic، ولازم تتحفظ حتى لو الرد 401، وإلا المهاجم مش هيتقفل.

## Q55. What is the difference between account lockout and IP rate limiting? How does a token bucket work?

**Answer:**
Lockout protects one account against many guesses (even from many IPs). A rate limiter protects the server against one source sending too many requests (even to many accounts). An attacker who tries one password on each of 10,000 accounts never reaches the lockout threshold of any account, but the per-IP limiter stops him. We need both. A token bucket gives each key (for example an IP) a bucket with a capacity (for example 10 tokens) that refills at a steady rate. Each request removes one token; with an empty bucket the answer is 429 Too Many Requests with a `Retry-After` header that says how many seconds to wait. It allows short bursts and enforces an average rate, and needs only two numbers per key (tokens and last refill time).

**ملاحظة:** القفل بيحمي حساب واحد، والـ limiter بيحمي السيرفر من مصدر واحد. التخمين بباسورد واحد على آلاف الحسابات بيعدّي من القفل بس بيقف عند الـ limiter.

## Q56. How can a login endpoint leak whether an account exists, and how do you stop it?

**Answer:**
Three channels, even when the error message is identical. (1) Status: if only real accounts can be locked, the 429 reveals which emails exist, so unknown emails must be counted and locked in the same way. (2) Time: checking a BCrypt hash takes about 100 ms, but an unknown email without a check returns in 2 ms, so the attacker only measures the response time. The fix is to run a dummy BCrypt check against a fixed hash when the email is unknown (and when the account has no password, for example Google-only), so every path pays the same cost. (3) Different messages or fields: use one generic error for unknown email, wrong password and no-password accounts. The same idea applies to registration and password reset.

**ملاحظة:** التسريب ممكن يجي من الرسالة أو من كود الرد أو من سرعة الرد. بنعمل BCrypt وهمي للإيميل الغلط عشان الزمن يبقى نفسه.

## Q57. Why should a rate limiter not trust the `X-Forwarded-For` header directly?

**Answer:**
Behind a proxy (Render, Vercel) the TCP connection comes from the proxy, so the real client IP is passed in `X-Forwarded-For`. But any client can send that header with any value, and what the proxy does with it matters: some proxies overwrite it, others only append their own entry at the end, which leaves a forged value at the start. A limiter keyed on a value the client can choose can be bypassed by sending a new fake IP with each request. This is subtle even with frameworks: Spring's `server.forward-headers-strategy=framework` puts the leftmost entry into `request.getRemoteAddr()`, so it is spoofable when the client can reach the API directly (we measured this in a test). Tomcat's `RemoteIpValve` (`native` strategy) does it more safely: it reads from the right and skips only the proxies you list as trusted, but then you must know your proxy chain. The defense in depth we use: a per-address bucket for the normal path, plus a global bucket that counts all callers together and ignores headers, plus per-account lockout, which does not depend on the IP at all. The lesson: never trust a header the client can write, and test the bypass instead of assuming.

**ملاحظة:** الـ header ده أي حد يقدر يكتبه. Spring بتاخد أول قيمة فيه، فلو العميل بيكلّم الـ API مباشرة يقدر يزوّر IP جديد كل طلب. عشان كده معانا bucket عام لكل الناس وقفل لكل حساب، ومبنعتمدش على الـ IP لوحده.

## Q58. What is the risk of an in-memory map of counters or buckets, and how do you bound it?

**Answer:**
If the key is attacker-controlled (an IP or an email), an attacker can create millions of different keys and fill the heap until the application crashes (out of memory), which is a denial of service created by the protection itself. We use a `Caffeine` cache with a maximum size and an expiry, so old or least-used entries are evicted automatically. The limits of an in-memory design: the state is lost on restart, and it is not shared between several instances, so it is right for one instance only. If we scaled out, the state would move to a shared store (the database or Redis). Also, to avoid storing personal data, the email key is stored as a hash.

**ملاحظة:** أي خريطة في الذاكرة مفتاحها بيجي من المستخدم لازم يكون لها حد أقصى وانتهاء صلاحية، وإلا المهاجم يملّيها.

---

# Email, outbox and verification

## Q59. Why should you not send an email inside the database transaction that creates the user?

**Answer:**
This is the dual-write problem: one action must change two systems (the database and the mail provider), and no transaction can cover both. If we send inside the transaction, two things can go wrong. (1) The mail is sent, then the transaction rolls back (a constraint fails later), so the user holds a link for an account that does not exist. (2) The transaction commits but the mail call fails or times out, and if we let that exception propagate, the whole registration is rolled back because of a mail problem. A network call also keeps a database connection busy for seconds, and with a small pool (we use 5) a slow mail server can block the whole application. Moving the send after the commit fixes (1) and the blocking, but a crash between the commit and the send still loses the mail. That last gap is what the outbox closes.

**ملاحظة:** مفيش transaction تغطي الـ database وخدمة الإيميل مع بعض. لو بعتنا جوه الـ transaction ممكن الإيميل يروح والتسجيل يتلغي، أو الإيميل يتأخر ويمسك connection من الـ pool.

## Q60. What is the transactional outbox pattern, and what delivery guarantee does it give?

**Answer:**
Instead of calling the mail provider directly, the business transaction inserts a row into an `outbox` table in the same transaction that creates the user. Both are saved together or neither is (atomic). A separate dispatcher reads pending rows, sends them, and marks them as sent. So a message cannot be lost by a crash: if we crash after the commit, the row is still there and the dispatcher sends it later. The guarantee is at-least-once: if the mail is sent but the process dies before the row is marked as sent, the dispatcher sends it again, so a duplicate is possible. Exactly-once delivery across two systems is not achievable in general, so the receiver or the message must tolerate duplicates (a second verification mail is harmless). For messages where a duplicate is harmful, add an idempotency key that the provider or the consumer checks. Trade-off: more code (table, dispatcher, retries, cleanup) and a small delay compared with sending directly.

**ملاحظة:** نكتب الرسالة في جدول جوه نفس الـ transaction، وعامل تاني يبعتها. مش هتضيع، بس ممكن تتبعت مرتين. ده اسمه at-least-once.

## Q61. What does `SELECT ... FOR UPDATE SKIP LOCKED` do, and why do we not hold the lock while calling the mail API?

**Answer:**
`FOR UPDATE` locks the selected rows until the transaction ends, and another transaction that wants the same rows normally waits. `SKIP LOCKED` makes it skip rows that are already locked instead of waiting, so several workers can take different rows from the same table at the same time without blocking or taking the same row twice. This turns a table into a safe work queue. If a worker held the lock (and a connection) during the HTTP call to the provider, a slow provider would pin connections and the pool would run dry. So the dispatcher uses a lease: a short transaction claims a row (increments `attempts` and pushes `next_attempt_at` a few minutes ahead) and commits; the send happens outside any transaction; a second short transaction marks the row sent, or schedules a retry with a back-off. If the process dies during the send, the lease expires and the row is picked up again (at-least-once again).

**ملاحظة:** SKIP LOCKED بيخلّي كل عامل ياخد صفوف مختلفة من غير ما يستنى. وما بنمسكش القفل أثناء الإرسال، بنحجز الصف بوقت (lease) ونرجع نكمّل بعد الإرسال.

## Q62. What are the pitfalls of `@TransactionalEventListener(AFTER_COMMIT)` and `@Async`?

**Answer:**
An `AFTER_COMMIT` listener runs after the transaction has ended, so any database write inside it is not part of that transaction and needs its own (`REQUIRES_NEW`), otherwise the write may silently not be saved. If the listener throws, the caller does not see it, because the business transaction is already committed. `@Async` runs the method on another thread: it only works if `@EnableAsync` is present (otherwise it silently runs synchronously), it does not work on a call from the same class (the proxy is bypassed, like `@Transactional`), exceptions do not reach the caller and must be caught and logged inside, and it needs a bounded thread pool (size and queue) so a burst cannot create unlimited threads. The security context and the MDC (request id) are thread-local and are not copied to the new thread unless you do it. In our design the event and `@Async` are only a fast path that asks the dispatcher to run now; the outbox row is the source of truth.

**ملاحظة:** بعد الـ commit مفيش transaction، فأي كتابة محتاجة واحدة جديدة. والـ @Async بيشتغل بس لو مفعّل، ومش بيشتغل من نفس الكلاس، والأخطاء بتضيع لو مالتقطتهاش.

## Q63. Why is email verification a `POST` from a frontend page and not a `GET` link, and why must consuming the token be one atomic statement?

**Answer:**
Mail security scanners and link-preview tools open every link in an email automatically. If a `GET` link consumed the token, the scanner would burn the single-use token before the person clicks. A `GET` should also never change state. So the link opens a frontend page, and the page sends a `POST` with the token. Consuming it is one statement, `UPDATE email_tokens SET used_at = now() WHERE token_hash = ? AND used_at IS NULL AND expires_at > now()`, and we check that exactly one row changed. A separate read and write would let two simultaneous requests both see an unused token and both succeed. The database locks the row, so only one `UPDATE` matches. Like refresh tokens, only the SHA-256 hash of the token is stored.

**ملاحظة:** برامج فحص الإيميل بتفتح كل رابط، فلو التفعيل GET كانت هتحرق التوكن. الـ UPDATE الواحد بيضمن إن طلب واحد بس ينجح.

## Q64. What is a Host header injection (reset link poisoning), and how do you prevent it?

**Answer:**
If the server builds the link in an email from the `Host` (or `X-Forwarded-Host`) header of the request, an attacker can request a password reset for a victim while sending `Host: evil.example`. The victim receives a genuine email from our service with a genuine token, but the link points to the attacker's site, which reads the token from the URL and uses it on the real site. Prevention: build links only from a fixed configuration value (`app.frontend-base-url`), never from request headers, and keep the token in a path or fragment that the frontend page reads and sends by `POST`.

**ملاحظة:** الرابط في الإيميل لازم يتبني من إعداد ثابت، مش من الـ Host header، وإلا المهاجم يخلّي الرابط يروح لموقعه.

## Q65. How can registration avoid revealing whether an email is registered, and what new risk does this create?

**Answer:**
Return the same response (202 "check your email") for a new and for an existing email, in about the same time, and put the difference inside the email: a new address receives the verification link, an existing address receives a notice that someone tried to register, with a hint to sign in or reset the password. An observer of the HTTP response learns nothing. The new risk is mail bombing: an attacker can submit a victim's address repeatedly, so the victim receives many emails from us, and our sending quota and sender reputation suffer. Mitigations: a per-address-and-endpoint rate limit, a per-email throttle (for example one mail per minute for the same address and type), and a daily cap per recipient.

**ملاحظة:** الرد واحد للإيميل الجديد والمكرر، والفرق في الإيميل نفسه. الخطر الجديد إن حد يغرق ضحية بإيميلات، فبنحط حد لكل إيميل.

## Q66. Why use an email provider's HTTP API instead of SMTP, and why do SPF, DKIM and DMARC need a domain you own?

**Answer:**
Many cloud hosts block outbound SMTP ports (25, 465, 587) to stop spam; Render's free services do. An HTTP API uses HTTPS on port 443, which is open, and it gives clearer errors and status codes than SMTP. For delivery, receiving servers check that the sender is allowed to use the domain in the From address: SPF lists the servers allowed to send for the domain, DKIM adds a cryptographic signature that the domain publishes a key for, and DMARC tells receivers what to do when both fail. These checks are DNS records on the domain, so you can only set them for a domain you control. You cannot authenticate `gmail.com`, so a provider cannot sign mail for a Gmail From address with a valid alignment, and such mail is rejected or goes to spam. That is why a real sender domain is part of going to production.

**ملاحظة:** Render بيقفل بورتات الـ SMTP فبنستخدم HTTP API. والـ SPF/DKIM/DMARC سجلات DNS لازم تكون على دومين إنت بتملكه، عشان كده مينفعش نرسل باسم Gmail.

## Q67. What is the outbox pattern in simple words, and where is it used?

**Answer:**
*The problem.* Many operations must change our database and also tell the outside world: send an email, call a payment API, publish an event to a message broker, notify another service. The database and the outside system cannot share one transaction, so one step can succeed while the other fails or never runs (for example, the user is saved but the process crashes before the email is sent). Doing the outside call first has the opposite problem (the call happened, the save failed).

*The idea.* Make the outside action a row in our own database. In the same transaction that saves the business data, insert a row in an `outbox` table that says "this message must be sent" (type, target, payload or a reference to it, status `PENDING`, attempts, next attempt time). Because it is one transaction, the business change and the message exist together or not at all. A separate component, the dispatcher (a relay), reads pending rows, performs the outside call, and then marks the row as sent, or schedules a retry with a back-off if it failed. A crash cannot lose the message, because it is stored durably before anything leaves the system.

*Guarantee and cost.* Delivery is at-least-once: if the call succeeded but the process died before the row was marked as sent, the message is sent again. So the receiver must tolerate duplicates (idempotent handling, or an idempotency key). Ordering between messages is not guaranteed unless you add it. It costs a table, a dispatcher, retry rules, cleanup of old rows, and a small delay.

*Where it is used.* Sending email, SMS and push notifications after a sign-up or order; webhooks to other systems; publishing domain events to Kafka or RabbitMQ from a microservice (the "order created" event must be published if and only if the order is saved); updating a search index or cache from the database; payment and billing flows. The dispatcher can be a polling job (our choice: simple, needs no extra infrastructure) or a tool that reads the database log (change data capture, for example Debezium), which is faster but needs more infrastructure.

*Alternatives and relatives.* Two-phase commit across systems (rare, slow, often not supported). Sending after commit without storing anything (simple, but a crash loses the message). The inbox pattern is the consumer-side twin: the receiver stores the ids of messages it already processed to ignore duplicates. When not to use it: when losing the message is acceptable, or when there is no outside effect.

*In this project.* Registration inserts the user, the consents and a `mail_outbox` row in one transaction. The dispatcher (right after commit and from a scheduled poller) sends the mail. If the mail provider is not configured or is down, the rows wait and are sent later, so nothing is lost. The same `SKIP LOCKED` technique is used for the job queue.

**ملاحظة:** الـ outbox معناها "صندوق الصادر". بدل ما نبعت الإيميل (أو أي حاجة بره السيستم) بنفسنا، بنكتب ورقة في جدول في نفس الـ transaction اللي بتحفظ البيانات، وعامل تاني يبعتها بعدين. زي مطعم: الكاشير بيكتب الفاتورة على اللوحة في نفس لحظة ما ياخد الفلوس، والعامل يوصّلها للمطبخ. لو العامل وقع الفاتورة لسه على اللوحة. العيب: ممكن الفاتورة تتنفذ مرتين (at-least-once)، فلازم المستقبل يتحمّل التكرار. بيُستخدم في: الإيميلات والـ SMS، والـ webhooks، ونشر الأحداث على Kafka أو RabbitMQ، وتحديث الـ search index، والمدفوعات.

## Q68. How do you design a safe "forgot password" flow?

**Answer:**
A reset link is a temporary key to the account, so every part must assume an attacker is trying it.
1. *Request.* Always answer the same (202) whether the email exists or not, otherwise the endpoint lists your users. Queue the mail instead of sending it in the request, so the response time does not show which case it was. Limit the rate per address and per account (a cooldown), so nobody can flood a victim's inbox.
2. *Token.* 32 random bytes from `SecureRandom`, stored only as a SHA-256 hash (a database leak must not give working links), short life (1 hour), single use, tied to a purpose (a verification token must not reset a password). A new request cancels the older unused tokens.
3. *Link.* Built from configuration, never from the `Host` header (host header injection would send the victim a link to the attacker's site). The token goes in the URL fragment (`#token=`), which browsers never send to a server, so it stays out of logs and `Referer` headers. The page then sends it in a POST body.
4. *Confirm.* Validate the new password first, so a weak password does not burn the token. Then, in ONE transaction: consume the token atomically (`UPDATE ... WHERE used_at IS NULL AND expires_at > now() RETURNING user_id`), store the new hash, and revoke every refresh token of the account. Invalid, used, expired and unknown tokens give one identical error.
5. *After.* Clear the failed-login counter and the lock (the owner must be able to sign in), and consider the address verified (receiving the mail proved ownership). Notify the owner that the password changed.

**ملاحظة:** اللينك ده مفتاح مؤقت للحساب. الرد ثابت عشان ما نكشفش مين عندنا، والـ token عشوائي ومتخزن hash ومرة واحدة وبساعة، واللينك من الإعدادات مش من الـ Host header، وبعد التغيير بنلغي كل الجلسات القديمة.

## Q69. Why revoke all refresh tokens when the password is reset?

**Answer:**
People reset a password mostly because they think someone else may have access. A refresh token lives for days or weeks and is independent of the password: if we only changed the password, an attacker who already holds a session (a stolen refresh token, or a device the owner lost) would stay signed in and keep renewing access tokens. Revoking every token of the account forces every device, including the attacker's, to sign in again with the new password. The access tokens that already exist still work until they expire (15 minutes here); that is the accepted cost of stateless JWTs. Revoke and password change must be in the same transaction: if the password changed but the revoke failed, the attacker would keep the session; if the revoke ran but the password did not change, the owner is logged out for nothing.

**ملاحظة:** الباسورد بيتغير، لكن الـ refresh token بيفضل صالح أيام. لو سبناه، اللي سارق الجلسة يفضل داخل. عشان كده بنلغي كل الـ tokens في نفس الـ transaction، وأقصى حاجة بتفضل شغالة هي الـ access token لحد ما يخلص (15 دقيقة).

## Q70. Why must the token use and the password change be one transaction, and why is the hash computed before it?

**Answer:**
If the token was consumed in one transaction and the password updated in another, a failure in between would burn the token without changing the password: the user holds a dead link and must start again (or worse, the reverse order lets the same link change the password twice). One transaction makes the steps all-or-nothing. BCrypt is deliberately slow (about 100 ms or more, more on a small host). A transaction holds a pooled database connection, and our pool has 5, so hashing inside it would let a few concurrent requests block everyone. So the controller flow is: validate, hash (no transaction), then one short transaction for the token, the update and the revocation. A side effect: a wrong token costs the same time as a right one. This is why `PasswordResetService` is not transactional and delegates to a second bean, `PasswordResetApplier`, that is (a call inside the same class would skip the transaction proxy).

**ملاحظة:** لو الـ token اتحرق والباسورد ما اتغيرش بسبب خطأ في النص، المستخدم يفضل معاه لينك ميت. فكل الخطوات transaction واحدة. والـ hash بنعمله قبلها لأنه بطيء، وما نمسكش connection من الـ pool (5 بس) وإحنا بنحسبه.

## Q71. A signed-in-with-Google user (no password) uses "forgot password". What should happen?

**Answer:**
The account has a verified address and no password. Resetting is safe because the only proof required is control of the mailbox, which is the same proof Google already gave. It gives the user a second way to sign in. Refusing would be worse: it would tell an attacker which addresses are Google-only (account enumeration), and it would leave a person who lost access to Google stuck. The risk to remember is account linking: an attacker who controls the mailbox could add a password, but the same attacker could already sign in with Google by controlling that mailbox recovery. Two rules keep it safe: the response is the same for every address, and the reset revokes all sessions.

**ملاحظة:** حساب Google بدون باسورد لما يعمل reset بياخد باسورد ويقدر يدخل بالطريقتين. الدليل هو التحكم في الإيميل، وده نفس اللي Google أثبته. لو رفضنا هنكشف أن الإيميل ده Google-only.

## Q72. What does PATCH mean, and how is it different from PUT and POST?

**Answer:**
They are HTTP methods that say what the client wants. `POST` creates a resource or runs an action (not idempotent: sending it twice may create two). `PUT` replaces the whole resource with the body (idempotent: sending it twice leaves the same state; fields missing from the body are reset). `PATCH` changes only the fields in the body and leaves the rest (it is not guaranteed idempotent by the standard, though a simple "set this field" patch is). We use `PATCH /me` with `{"preferredLanguage":"ar"}` because the user changes one field of their profile; a `PUT` would force the client to resend email and everything else. A good side effect: the request type lists exactly what can be changed, so `role` is simply not a field of it (no mass assignment).

**ملاحظة:** PATCH معناها "عدّل جزء". PUT بتستبدل الحاجة كلها، وPOST بتعمل حاجة جديدة. بنستخدم PATCH لأننا بنغيّر حقل واحد (اللغة).

## Q73. Why is the role read from the database on every request instead of from the JWT?

**Answer:**
A JWT is signed and stateless: whatever is inside is trusted until it expires. If the role were a claim, a demoted or suspended admin would keep admin rights until the token ends (15 minutes here, much longer with a long-lived token), and nothing could take them back earlier. Reading the user row on every request makes role and status changes effective immediately. The cost is one primary-key lookup per request, which is cheap and which we need anyway for the suspended check; the same row also carries other fields such as the saved language, so they come free. A fully stateless design avoids that query but accepts the delay (or adds a revocation list, which brings the state back).

**ملاحظة:** لو الدور جوه الـ token، الأدمن اللي اتشال يفضل أدمن لحد ما الـ token يخلص. بنقراه من الـ DB كل طلب عشان التغيير يسري فورًا، وتكلفته lookup واحد بالـ id.

## Q74. hasRole vs hasAuthority, and a chain rule vs @PreAuthorize?

**Answer:**
An authority is just a string. A role is an authority with the prefix `ROLE_`: `hasRole("ADMIN")` checks the authority `ROLE_ADMIN`, while `hasAuthority("ROLE_ADMIN")` is the same check written out; use `hasAuthority` for fine permissions such as `invite:create`. A rule in the filter chain (`requestMatchers("/api/v1/admin/**").hasRole("ADMIN")`) is central and applies to every present and future route under the path, so a new admin controller is protected by default; it works on URLs only. `@PreAuthorize("hasRole('ADMIN')")` (needs `@EnableMethodSecurity`) sits on the method, can use arguments and the return value (`#id == principal.id`), and works for any call that passes through the Spring proxy, not only HTTP; but it can be forgotten, and a call from inside the same class skips the proxy. A common approach: the chain for coarse rules and default deny, method security for ownership rules. A user without a token gets 401 (who are you?); a signed-in user without the role gets 403 (I know you, but no).

**ملاحظة:** hasRole("ADMIN") هي نفسها hasAuthority("ROLE_ADMIN"). قاعدة الـ chain مركزية وبتحمي أي مسار جديد تحت /admin، و@PreAuthorize على الـ method وأدق لكن ممكن تتنسي. 401 يعني مش معروف، و403 يعني معروف بس مش مسموح.

## Q75. How do you design an invite code that is safe to hand out?

**Answer:**
Generate it on the server with a cryptographic random generator, never from a counter, time or user data. Make it long enough that guessing is hopeless given the rate limit (ours: 12 characters of 32 symbols = 60 bits, with limited uses and a rate-limited endpoint), and readable, because people copy it from chat or type it: drop confusable characters (I, L, O, U) and normalize what the user types (upper case, no spaces or dashes). Store only a hash (SHA-256 is enough for a high-entropy random secret; a slow hash such as BCrypt is for low-entropy passwords), show the clear text once in the creation response and never log it. Add limits: number of uses, expiry, revocation. Make using it one atomic `UPDATE ... WHERE used_count < max_uses ... RETURNING id`, so two simultaneous registrations cannot take the last use, and give the same error for unknown, used, expired and revoked codes so nobody can tell them apart. Restrict creation to admins and log who created which invite id.

**ملاحظة:** الكود عشوائي من السيرفر، مقروء (من غير حروف ملتبسة)، بنخزن الـ hash بس ونعرضه مرة واحدة، وفيه حد للاستخدام والانتهاء، والاستهلاك atomic.

## Q76. A user chose Arabic in the account settings, but the page is in English today. In which language should API errors be?

**Answer:**
In the language of the page, which is what the client sends in `Accept-Language`. The server cannot see the page, only the header, and the client is the one that knows which language the user is using right now. If the saved preference overrode the header, the page would be English and its error messages Arabic. The saved preference still has jobs where no request exists: e-mails sent by a background worker, and the language a new device starts in (the client reads it from `GET /me` and then sends the matching header). So: request-scoped text follows the request, text produced without a request follows the stored preference. This is the usual content negotiation rule: let the client say what it wants per request, and store a default only for the cases where the client is absent.

**ملاحظة:** رسائل الأخطاء بتتبع لغة الصفحة (الهيدر). اللغة المحفوظة للإيميلات ولبداية الجهاز الجديد بس.

## Q77. What is the difference between OAuth 2.0 and OpenID Connect, and between an access token and an ID token?

**Answer:**
OAuth 2.0 is about *authorization*: it lets an application obtain a token to call an API on a user's behalf (read my calendar). It says nothing standard about who the user is. OpenID Connect (OIDC) is a thin identity layer on top of OAuth 2.0 (adds the `openid` scope, the *ID token*, the `userinfo` endpoint and standard claims). The **ID token** is a signed JWT for the *client application*: it states who authenticated (`sub`, `email`, `email_verified`), who issued it (`iss`), for whom it is meant (`aud` = our client id), when (`iat`, `exp`) and the `nonce` we sent. It is meant to be read by us once, not sent to other APIs. The **access token** is for calling an API (Google's userinfo or other Google APIs); the resource server decides what it accepts, and the client treats it as opaque. For "Sign in with Google" we need identity, so we use OIDC and mostly the ID token; we do not need Google API access, so we do not keep the access token. Using an OAuth access token as proof of identity is a classic mistake (a token issued to another app could be replayed to us); the ID token's `aud` check prevents it.

**ملاحظة:** OAuth2 معناه "اسمح لتطبيق يعمل حاجة باسمي". OIDC بيزوّد "أنا مين" عن طريق الـ ID token. الـ ID token لينا إحنا (فيه sub والإيميل)، والـ access token لاستدعاء API.

## Q78. Explain the Authorization Code flow, and why the code is exchanged on the server.

**Answer:**
1. The user clicks the button; our backend redirects the browser to Google with `client_id`, `redirect_uri`, `scope`, `state`, `nonce` and a PKCE `code_challenge`.
2. The user signs in at Google and agrees. Google never shows the password to us.
3. Google redirects the browser back to our `redirect_uri` with a short-lived, single-use `code` and our `state`.
4. Our backend calls Google's token endpoint directly (server to server, over TLS) with the code, the `client_secret` and the PKCE `code_verifier`, and receives the ID token (and an access token).
5. We validate the ID token (signature from Google's keys, `iss`, `aud`, `exp`, `nonce`) and read `sub` and the email.
The tokens never pass through the browser, so they cannot leak through the URL, history, extensions or Referer headers. The code in the URL is useless without the `client_secret` (and the PKCE verifier), which only the server has. The older *implicit* flow returned tokens directly in the URL fragment; it is deprecated because of exactly that exposure.

**ملاحظة:** المتصفح بياخد code مؤقت ومالوش قيمة لوحده. السيرفر هو اللي بيبدّله بالـ token من Google بالسر (client secret)، فالـ token ما بيمرش على المتصفح أبدًا.

## Q79. What are `state`, `nonce` and PKCE, and which attack does each stop?

**Answer:**
`state`: a random value we put in the request and check when the browser returns. It stops *login CSRF*: an attacker cannot make your browser finish a login that the attacker started (which would sign you in to the attacker's account), because the returned `state` must match the one stored for this browser's session. `nonce`: a random value placed inside the ID token by Google and checked by us. It stops *replay of an ID token* (an old or stolen token cannot be accepted for a new login). PKCE (Proof Key for Code Exchange): we send the hash of a secret (`code_challenge`) at the start and the secret itself (`code_verifier`) when exchanging the code. It stops *authorization code interception*: someone who steals the code (malicious app on a phone, a leaked log) cannot exchange it because they lack the verifier. PKCE is mandatory for public clients (mobile and single-page apps, no secret) and recommended even for confidential clients like ours. Spring Security handles `state` and `nonce` automatically; we added PKCE with `OAuth2AuthorizationRequestCustomizers.withPkce()`.

**ملاحظة:** state بيمنع حد يفرض عليك تسجيل دخول بدأه هو. nonce بيمنع إعادة استخدام ID token قديم. PKCE بيمنع حد يسرق الـ code ويبدّله.

## Q80. Why does the Google login use an HttpSession in an otherwise stateless API, and how do you keep the two apart?

**Answer:**
Between the redirect to Google and the return, the server must remember the `state`, `nonce` and PKCE verifier of *that browser*. Spring Security stores them by default in the HttpSession (a cookie holds the session id; the data stays on the server). Alternatives: store the authorization request in a signed or encrypted cookie, or in a shared store. We kept the default but contained it: a separate `SecurityFilterChain` (`@Order(1)`, matched only for `/api/v1/auth/oauth2/**`, session policy `IF_REQUIRED`) while the API chain stays `STATELESS`; the session cookie is limited by `server.servlet.session.cookie.path` to that prefix, `HttpOnly`, `SameSite=Lax` (the return from Google is a top-level GET, which Lax allows), 10 minutes; and the success and failure handlers invalidate the session and clear the SecurityContext, so no OAuth login lingers. After that, authentication is again only our JWT plus the refresh cookie. A test proves that normal API calls never create a `JSESSIONID`.

**ملاحظة:** الـ session مطلوبة بس عشان نحفظ state/nonce/PKCE لحد ما المستخدم يرجع من Google. عزلناها في chain تانية وبمسار cookie محدود، وبنمسحها بعد النجاح، وباقي الـ API stateless.

## Q81. Why identify a Google user by `sub` and not by e-mail?

**Answer:**
`sub` is the stable, unique, never-reused identifier of the account at that provider. The e-mail can change (a user renames the address, a company changes domain), can be recycled (an address freed and assigned to someone else), and for some providers is not verified. If we matched by e-mail alone, whoever controls an address at the provider could take over a local account with the same address (account takeover); a recycled address would give a stranger an old user's data. So we store `google_sub` and look users up by it. Linking an existing password account to a Google identity by e-mail is allowed only under strict conditions (the Google e-mail is `email_verified`, and our account's address is also verified), which is the S1-10 rule. The same reason is why a test proves that "same e-mail, different `sub`" does not sign in.

**ملاحظة:** الإيميل ممكن يتغير أو يتعاد استخدامه. الـ sub ثابت ومميز لكل حساب Google، فبنربط بيه. الربط بالإيميل بشروط صارمة في S1-10.

## Q82. Why must tokens never travel in the redirect URL after the login, and what do we do instead?

**Answer:**
A URL is copied into the browser history, proxy and server access logs, analytics, and the `Referer` header sent to other sites; any script or extension can read it. A token there is a leaked token. After the Google login our backend sets the refresh token in an `HttpOnly` cookie (which scripts cannot read) and redirects the browser to `/auth/callback?status=ok`, which contains no secret. The frontend page then calls `POST /auth/refresh`; the browser attaches the cookie and the response body carries a fresh access token, which the app keeps in memory. The same reasoning is behind putting e-mail verification and reset tokens in the URL *fragment* (`#token=`), which browsers never send to any server, and posting them in a request body. Failures use stable error codes in the query (`?error=GOOGLE_ACCESS_DENIED`), never provider messages.

**ملاحظة:** أي حاجة في الـ URL بتتسرب (history، logs، Referer). فبنرجّع المتصفح بـ status بس، والـ token بييجي من /auth/refresh عن طريق الـ cookie.

## Q83. What is the account pre-hijacking attack, and how does the Google linking rule stop it?

**Answer:**
An attacker who knows your address registers a password account for it *before* you ever use the site; the account stays unverified because the attacker cannot open your mailbox. Later you sign in with "Sign in with Google" using the same address. If the site links your Google identity to the existing account because "the e-mails match", the attacker still knows the password and now shares your account (and sees everything you add). The same class of bug exists with any identity provider and with password reset. The rule: only treat an address as proof of identity when it has been *verified on both sides*. We link Google to an existing account only if Google says `email_verified` and our account's `email_verified_at` is set. If our account is unverified, nobody proved they own the address, so we never link it; we make the person complete a normal sign-up, and in the same transaction delete the unverified account (its password dies with it) and create the Google one. The reset flow follows the same idea: confirming a reset replaces the password and verifies the address.

**ملاحظة:** المهاجم بيسجل بإيميلك قبلك بباسورد من عنده. لو ربطنا Google بالحساب ده بس عشان الإيميل واحد، يفضل عارف الباسورد. فبنربط بس لو الإيميل متأكد منه عند الاتنين، والحساب غير المفعّل بنمسحه ونعمل واحد جديد.

## Q84. How do you carry a half-finished sign-up across redirects without a server session?

**Answer:**
After the Google login we know the verified identity but still need an invite code and the consent, which the person types on a page. The state between "Google said who" and "the form is submitted" has to live somewhere. Options: a server-side session (state on the server, a session cookie), a database row with a random id, or a signed value kept by the browser. We use a short-lived signed JWT in an `HttpOnly` cookie (`aw_gsignup`): it holds only the Google `sub` and e-mail, expires in 10 minutes, is limited to `Path=/api/v1/auth/google`, and the invite endpoint takes the identity from it and never from the request body. Signing means the browser cannot change the claims; `HttpOnly` means scripts cannot read it. Because it is stateless it survives restarts and several instances, and nothing needs cleaning up. Costs: it cannot be revoked before it expires (the 10 minutes and the "first success clears it, unique indexes stop a second account" design make that harmless), and its content is readable by the user (signed, not encrypted), which is fine because it contains only that person's own data.

**ملاحظة:** بدل session على السيرفر، بنحط الهوية اللي Google أكدها في cookie موقّعة لمدة 10 دقايق. المتصفح ما يقدرش يغيّرها، والـ endpoint بياخد الإيميل والـ sub منها بس.

## Q85. Why use the same signing key for two kinds of token, and how do you stop one being accepted as the other?

**Answer:**
Reusing one key is acceptable when the tokens are separated by *what they are for*, checked strictly. Token confusion is the risk: a token signed by us but meant for something else is replayed where another kind is expected (a pending-signup token sent as an access token, or the reverse). Defences, all verified in tests: a different `aud` per purpose (the access-token decoder requires the app audience, the signup decoder requires `<audience>:google-signup`), an explicit `purpose` claim checked by the signup decoder, the algorithm fixed on the decoder (never read from the token), and different transport (a cookie scoped to one path versus the `Authorization` header). A separate key per purpose gives defence in depth and lets you rotate them independently, at the cost of one more secret to manage; with strict audience and purpose checks the single key is a reasonable trade for a small system, and the key can be split later without changing the rest.

**ملاحظة:** نفس المفتاح بس كل token ليه aud وpurpose مختلفين، والـ decoder بيتحقق منهم. اختبار بيثبت إن الـ cookie مش بتتقبل كـ access token والعكس.

## Q86. Why is the invite endpoint of the Google flow rate limited and protected with a custom header, though it needs a signed cookie?

**Answer:**
Rate limit: the invite code is a secret that gates registration. The endpoint accepts guesses of it, just like `/auth/register`, so it must have the same brute-force protection; otherwise it would be the weakest door. Anyone can obtain a valid pending cookie for free by completing a Google login with their own Google account, so "needs a cookie" is not a barrier against guessing. Custom header: the cookie is attached by the browser automatically, so a malicious site could make the visitor's browser send a cross-site request that uses it (CSRF). `SameSite=Lax` already blocks cross-site POSTs, and requiring `X-Requested-With` adds a second layer: a browser cannot add a custom header to a cross-site request without a CORS preflight, which our allowlist refuses. Both are cheap and each covers a failure of the other (an older browser without SameSite support, a misconfigured CORS rule).

**ملاحظة:** الكود سر بيحمي التسجيل، فأي endpoint بيقبل تخمينه لازم يتحمي بـ rate limit. والـ header المخصص طبقة تانية ضد CSRF جنب SameSite.

## Q87. What can go wrong when two requests finish the same sign-up at the same moment, and how is it handled?

**Answer:**
A double click, a retry or an attacker with a copied cookie can send the same "complete the sign-up" request twice at once. Both would pass the early checks ("no user with this sub", "invite has a use left") and both would try to insert the user. The database is the referee: a unique index on `google_sub` and the unique index on `lower(email)` let exactly one insert succeed; the other fails with a `DataIntegrityViolationException`, which rolls back *its* transaction, so its invite use (taken by an atomic `UPDATE ... used_count + 1`) is given back automatically. The service catches it and answers the same "start again" error as an expired cookie; the next Google login then just signs the person in. The test fires six parallel requests with one cookie and asserts exactly one user, one invite use consumed, one 200 and five 401. General rule: never rely on "check then insert" for uniqueness; put the invariant in a constraint and handle the violation.

**ملاحظة:** الـ checks في الكود ممكن تعدّي مرتين مع بعض، فالضامن الحقيقي هو الـ unique index في الداتابيز. اللي يخسر الـ transaction بتاعته تتلغي والـ invite بيرجع.


## Q88. Why put file storage behind an interface (port and adapter), and what does a contract test add?

**Answer:**
The application needs "put these bytes under a key, read them back, delete them". Where the bytes live (a folder, MinIO, Cloudflare R2, AWS S3) is a deployment detail that changes: free tiers end, providers change prices. If business code called the AWS SDK directly, every change would touch many files and every test would need a network. With a `StorageService` interface, the business code depends on the idea, and each store is an adapter chosen by configuration (`@ConditionalOnProperty`), so only one bean exists. Tests use the folder adapter and run in milliseconds. The risk of two implementations is that they drift ("works locally, fails in production"). A contract test removes that: one abstract test class states the rules (missing key means not found, deleting twice is fine, ranges are cut at the end, unsafe keys are refused), and each adapter has a tiny subclass that only builds it. Every adapter must pass the same tests, including the real MinIO in a container, and the real R2 when the author supplies credentials.

**ملاحظة:** الواجهة بتخلي الكود ما يعرفش الملفات فين. واختبار العقد (contract test) بيضمن إن المحلي وMinIO وR2 بيتصرفوا زي بعض بالظبط.

## Q89. How do you prevent path traversal when a key becomes a file path?

**Answer:**
Path traversal is when input like `../../etc/passwd` makes code read or write outside the intended folder. Defences, in layers: (1) keys are made by the server (`src/<uuid>`), a user never chooses one, so the database stores keys, not names; (2) one shared rule validates every key before any use: only letters, digits, `.`, `_`, `-` in segments separated by single `/`, no `..`, no leading dot or slash, no backslash, bounded length, and the same rule runs in the S3 adapter so both behave the same; (3) the local adapter resolves the path, normalizes it and checks it still starts with the root (defence in depth, in case rule 2 has a gap); (4) tests cover many hostile keys against every operation, and prove an outside file is untouched. An unsafe key is an `IllegalArgumentException`, because it is a bug or an attack, not an expected storage failure. A common mistake is checking with `contains("..")` only; encoded forms, absolute paths and platform separators are why an allowlist of characters plus a final containment check is better.

**ملاحظة:** الحماية على طبقات: المفتاح بيعمله السيرفر، وقاعدة allowlist، وبعدين نتأكد إن المسار النهائي جوّه الفولدر الأساسي.

## Q90. Why upload from a file or stream, not a `byte[]`, and what does the S3 checksum setting do?

**Answer:**
A 100 MB upload held as `byte[]` takes 100 MB of heap per request; on a small free host a few simultaneous uploads cause `OutOfMemoryError`. The SDK's `RequestBody.fromFile` streams from disk and knows the length, so memory stays small, and reads (`getObject`) return a stream the caller copies to the HTTP response. Rules that follow: close every stream, never buffer, and use the synchronous client for simple blocking code. About checksums: newer AWS SDK v2 versions compute an additional checksum for every request and validate it on every response by default. Real AWS accepts that, but some S3-compatible services (older MinIO, some R2 operations) reject the extra headers or the trailing-checksum encoding. Setting `requestChecksumCalculation` and `responseChecksumValidation` to `WHEN_REQUIRED` sends them only where the S3 API demands. This is why the adapter is tested against the real stores and not only against mocks: the failure only appears with the real server.

**ملاحظة:** الرفع من ملف بيحافظ على الذاكرة. وإعداد الـ checksum بيمنع مشاكل مع MinIO وR2 اللي مش بيدعموا الإعداد الافتراضي الجديد للـ SDK.

## Q91. Path-style or virtual-hosted-style S3 URLs, and when does each matter?

**Answer:**
Virtual-hosted style puts the bucket in the host name (`https://my-bucket.s3.amazonaws.com/key`); path-style puts it in the path (`http://localhost:9000/my-bucket/key`). AWS prefers the first, but it needs DNS to resolve `my-bucket.<host>` to the server, which fails for `localhost`, plain IP addresses and Docker service names. MinIO in development therefore needs path-style (`forcePathStyle(true)`), and an endpoint override to point the SDK at it instead of AWS. R2 accepts both; the region is the fixed word `auto`. Making these settings configuration (`app.storage.path-style`, `endpoint`, `region`) means the same code runs against MinIO in development and R2 in production.

**ملاحظة:** MinIO على localhost مش بيقدر يحلّ اسم bucket.localhost، فبنستخدم path-style. وده إعداد، مش كود مختلف.

## Q92. A file is written to storage but the database transaction then fails (or the reverse). What happens, and how do you design for it?

**Answer:**
There is no transaction spanning a database and an object store, so each step can fail alone. Writing the object first and the row second can leave an orphan object (no row points to it); writing the row first can leave a row that points to nothing. Strategies: order the steps so the failure that remains is harmless and easy to find (reserve the row first, write the object, then mark the row complete; or write the object under a server-made unique key and record it afterwards), clean up in a `finally` or compensating step when the failure is seen, and run a periodic sweep that deletes objects without rows and fails rows without objects, older than a safe age (for example 24 hours, so an upload in progress is never deleted). Deletes are idempotent (deleting a missing key succeeds) so a retry is always safe. We record this as a known limitation until the sweep exists, because it needs the clips tables (next tasks).

**ملاحظة:** مفيش transaction واحدة بتشمل الداتابيز والتخزين. بنرتّب الخطوات، ونمسح عند الفشل، وفي sweep دوري يمسح اليتيم. لحد ما نبنيه متسجل كقيد معروف (L30).

## Q93. What is a check-then-act race, and how did you stop it in the quota?

**Answer:**
The limit is 3 clips and the user has 2. Two uploads arrive at once. Each runs "count clips: 2, so there is room" and each inserts one: the user now has 4. Each check was correct when it ran; the pair was wrong, because the state changed between the check and the action. `@Transactional` alone does not fix this: at the default READ COMMITTED level both transactions can read 2 before either commits. The fix is to make the check and the insert one step that two requests of the same user cannot interleave. We lock the user's row first (`SELECT ... FOR UPDATE`), then count, then insert, then commit. The second request waits at the lock, and when it gets the lock its count already includes the first insert, so it is refused. The test starts 8 threads at the same instant with room for 3 and asserts exactly 3 succeed, repeated 20 times; with the lock removed the same test fails 20 of 20, which proves it can detect the bug.

**ملاحظة:** الفحص ثم الإضافة لازم يبقوا خطوة واحدة. بنقفل صف المستخدم، وبعدين نعدّ ونضيف. الاختبار بيفشل 20 من 20 من غير القفل، فده دليل إنه بيكشف المشكلة.

## Q94. Why count after taking the lock, not before?

**Answer:**
If the count is read first and the lock taken afterwards, the number may already be stale when the lock is granted: another request could have inserted a clip and committed in between. In PostgreSQL's default READ COMMITTED isolation each statement sees the data committed when that statement starts, so a count issued after the lock is acquired sees everything committed by earlier lock holders. The order is therefore: lock, read, decide, write, commit. The lock is held only for those few statements and never during the slow file upload, so it only delays requests of the same user for milliseconds, and users do not block each other.

**ملاحظة:** الترتيب مهم: قفل، ثم عدّ، ثم إضافة. لو عدّينا قبل القفل ممكن يكون العدد قديم.

## Q95. Pessimistic or optimistic locking, and where do you use each?

**Answer:**
Pessimistic locking assumes a conflict is likely and prevents it by making others wait (`SELECT ... FOR UPDATE`). It fits a short critical section where a wrong result is expensive, like reserving quota. Optimistic locking assumes conflicts are rare: each row has a version number, an update says "change this row only if the version is still N" and increments it; if someone else changed it first, zero rows match and the update fails (`OptimisticLockingFailureException`, which we map to 409) and the caller can reload and retry. It needs no database lock and fits user edits of one clip, where two simultaneous writers are rare and a retry is fine. We use both: the user-row lock for quota, `@Version` on the clip for concurrent changes to one clip (tested: the second writer is refused instead of silently overwriting the first). Alternatives for the quota: SERIALIZABLE isolation (the database detects conflicts and aborts one transaction, so every caller needs retry logic) or a counter column (needs care with every delete and failure).

**ملاحظة:** القفل المتشائم للحاجات القصيرة والحساسة (الحصة)، والتفاؤلي (@Version) للتعديل المتزامن على نفس الصف. الاتنين موجودين عندنا.

## Q96. Why use a UUID for the clip id and generate it in Java?

**Answer:**
The id appears in URLs (`/clips/{id}`). Sequential numbers can be guessed and enumerated (`/clips/1`, `/clips/2`); a random UUID cannot, which is defence in depth next to the ownership check (a guessed id of someone else's clip must still return 404). Generating it in Java (`GenerationType.UUID`) means the id exists before the insert, which we need because the storage key (`src/<uuid>`) is built from it and the file may be written around the insert. The database keeps `DEFAULT gen_random_uuid()` as a safety net for rows made by other tools. The cost is a larger index than a bigint and random insert positions; at this scale it does not matter. A UUID is not a secret: ownership checks are still required on every route.

**ملاحظة:** الـ UUID مش بيتخمّن. بنولّده في Java عشان محتاجينه قبل الـ insert (مفتاح التخزين). بس هو مش بديل عن فحص المالك.

## Q97. Why does the database also have a CHECK (`ck_done_has_output`) if the code validates?

**Answer:**
Application code is one writer among several: a later feature, a migration, a manual fix, a bug in another service, or a race can write a row the code never intended. A CHECK constraint is the last line: whatever wrote the row, a clip in state DONE cannot exist without an output key, an expiry date and a done date, so every reader (download, retention sweep) may rely on that invariant instead of defending against nulls. We test it by trying to insert the broken rows directly with SQL and asserting they fail. The rule of thumb: validate in code for good messages and fast feedback, enforce invariants in the database for safety.

**ملاحظة:** الكود ممكن يغلط أو يتغيّر، والـ CHECK في الداتابيز بيضمن إن الصف الغلط مستحيل يتكتب أصلًا.

## Q98. Why cache the limits for a few seconds, and what is the cost?

**Answer:**
Every reservation needs the limits. Reading the settings table each time adds a query to a hot path (and wakes a sleeping serverless database). A short in-memory cache (Caffeine, 15 seconds) removes most of those queries. The cost is staleness: an admin who changes a limit sees it apply within 15 seconds, and with several app instances each has its own cache. It is acceptable because limits rarely change and a few seconds of delay harms nothing; the cache time is configuration (0 turns it off), and the cache is tested with a fake ticker (a controllable clock) instead of `Thread.sleep`, so the test is fast and not flaky. A missing or broken setting throws instead of being treated as "no limit": a feature that guards a resource must fail closed.

**ملاحظة:** الكاش 15 ثانية بيخفف الشغل على الداتابيز، والتغيير بيبان بعد 15 ثانية بالكتير. واختبرناه بساعة مزيفة من غير sleep، والإعداد الغلط بيوقف الميزة مش بيفتحها.

## Q99. How do you run an external program from Java without deadlocks?

**Answer:**
A child process writes its output to pipes of limited size (about 64 KB). If the parent only calls `waitFor()` and never reads, the pipe fills, the child blocks on its next write, and both wait forever. The fix is to drain stdout and stderr continuously, each in its own thread, from the moment the process starts. Reading one stream after the other is not enough, because the one you are not reading can fill up. I keep only a bounded part: stdout up to a configured limit (ffprobe JSON, 1 MB) and the last 8 KB of stderr in a ring buffer, so a program that writes megabytes cannot use our memory. The tests run a child that floods stderr with 5 MB and one that writes 3 MB to stdout, and assert that both finish.

**ملاحظة:** لازم نقرا الـ stdout والـ stderr طول الوقت في threads منفصلة وإلا الأنبوبة تتملي والبرنامج يقف. وبنحتفظ بجزء صغير بس عشان الذاكرة.

## Q100. How do you stop a hung child process, and why kill the whole tree?

**Answer:**
`process.waitFor(timeout)` returns false when the time is up. Then I call `process.descendants()` and `destroyForcibly()` on each, and on the process itself. Killing only the parent can leave its children running as orphans, using CPU and memory (on a 512 MB host that matters), and once the parent is dead you can no longer find them through it. I test it with a parent program that starts a sleeping grandchild and prints its pid: after the timeout the test checks that the grandchild is no longer alive. The test uses Java itself as the child program, so it behaves the same on Windows and Linux. Children also do not die with the JVM, so the executor tracks running processes and kills them in a `@PreDestroy` hook.

**ملاحظة:** بنقتل الأحفاد الأول وبعدين الأب، وبنختبر إن مفيش عملية يتيمة فاضلة. والبرنامج الخارجي ما بيموتش لوحده لو التطبيق وقف.

## Q101. How do you prevent command injection when you call ffmpeg?

**Answer:**
I never build a shell string. The command is a `List<String>` given to `ProcessBuilder`: each element is exactly one argument and no shell parses it, so characters like `;`, `&&` or backticks are plain text. File names in the arguments are generated by the server (UUID keys), never taken from the user, and the user-chosen name is only for display. Two more layers: the child receives an allowlisted environment (no `JWT_SECRET`, no database password), and stdin is closed. A test passes an argument like `a; touch hacked && echo $HOME` and checks that it arrives unchanged and that no `hacked` file appears.

**ملاحظة:** الأمر قايمة مش نص، فمفيش shell يفسّر علامات زي `;`. وأسماء الملفات من عندنا مش من المستخدم.

## Q102. Why does ffprobe get the duration from the container (`format`) and not the stream?

**Answer:**
Many MP3 files do not store a duration in the audio stream, but the container-level `format.duration` is almost always there. A silent video is a valid file with no audio stream, so the probe returns `hasAudio=false` (the upload will reject it with a clear message), while a corrupt file or a text file named `.mp3` makes ffprobe exit with an error, which I report as an exception. The difference matters: one is "valid but unusable", the other is "not media at all". Also a missing ffprobe is a different exception flag (`notInstalled`) because it is our fault, not the user's.

**ملاحظة:** المدة بنقراها من الـ format مش الـ stream. وفيديو من غير صوت غير ملف تالف، وغير إن البرنامج نفسه مش متثبت.

## Q103. How do you test code that needs a real binary, and keep CI honest?

**Answer:**
Tests that need ffprobe are tagged `@Tag("ffmpeg")` and use `Assumptions` so a developer without ffmpeg still gets a green build locally. The danger is a silent skip in CI: the suite looks green while nothing was tested. So the workflow installs ffmpeg and sets `REQUIRE_FFMPEG=true`, and the test turns a missing binary into a failure in that case. The inputs are tiny fixture files (2 seconds each, about 450 KB in total) generated once with ffmpeg and committed; `.gitattributes` marks them binary so Git on Windows never changes their line endings.

**ملاحظة:** الـ skip الصامت في الـ CI خطر، فبنفرض الفشل لو البرنامج مش موجود. والملفات الصغيرة ثابتة ومعلّمة binary عشان git على Windows ما يبوّظهاش.

## Q104. How do you handle a 150 MB upload without loading it in memory?

**Answer:**
Three things. First, multipart parsing is configured to always spool to disk (`file-size-threshold=0`). Second, the service copies the stream to a work file with a fixed 64 KB buffer and a byte counter that stops at the limit, so memory use does not depend on the file size and an endless body cannot fill the disk. Third, ffprobe and the storage `put` work from the file on disk. I prove it with a real-server test: a 100 MB WAV is streamed (generated on the fly, so the test does not hold it either), and a sampler forces a garbage collection and measures the live heap during the upload; the growth must stay under 50 MB. MockMvc cannot show this, because it keeps the body in memory, so the test starts a real Tomcat.

**ملاحظة:** الملف بيتنسخ على القرص بـ buffer ثابت وعدّاد حد أقصى، فالذاكرة ما بتتأثرش بحجمه. واختبرنا ده بسيرفر حقيقي لأن MockMvc بيحط الـ body في الذاكرة.

## Q105. Why reserve the quota before you receive the file, and how is that possible with multipart?

**Answer:**
If a user is over the limit, receiving 150 MB just to refuse it wastes bandwidth, disk and time. The authentication filter and the `Content-Length` pre-check use headers only. With `spring.servlet.multipart.resolve-lazily=true` the body is not parsed until the code calls `request.getPart("file")`, so the controller reserves the room first (a short transaction that locks the user row) and only then asks for the part. The trade-off is that the file name lives inside the body, so the clip is created with placeholder names that are replaced when the upload succeeds, and a wrong extension is only noticed after the body arrived.

**ملاحظة:** الـ multipart بيتحلّل متأخر عشان نحجز الحصة الأول. والتنازل إن اسم الملف جوه الـ body، فبنحط اسم مؤقت.

## Q106. An upload fails half way. How do you guarantee nothing leaks?

**Answer:**
Everything after the reservation is in one try block: any exception releases the reservation (the clip row is deleted in its own short transaction), removes the stored object if it was already written (best effort), and a `finally` deletes the work file. The cases are tested: a bad file, a too-long recording, a file over the limit, a missing part, a storage failure made with a Mockito spy, and a real client that closes the socket in the middle of the body (real Tomcat). If the server itself crashes the code cannot clean up, so an orphan sweep for old PENDING_UPLOAD rows is planned and recorded as a limitation.

**ملاحظة:** أي فشل بيرجّع الحصة ويمسح الملف المؤقت وأي object اتكتب. والانهيار الكامل بيتعالج بكنس لاحقًا.

## Q107. Why check the first bytes of the file as well as the extension and ffprobe?

**Answer:**
The extension and the Content-Type header are chosen by the client, so they prove nothing. Magic bytes (`ID3` or an MPEG sync for mp3, `RIFF....WAVE`, `ftyp` for mp4/m4a) are a cheap check that the content at least claims to be what the name says, done before starting a process. ffprobe is the final judge: it decides whether there is a real audio stream and gives the duration. Each layer catches different cases: a renamed text file fails on the bytes, a file with a valid header but garbage inside passes the bytes and fails in ffprobe, and a silent video passes both and is refused for having no audio.

**ملاحظة:** الامتداد بيتزوّر، والبايتات الأولى فحص رخيص، وffprobe هو الحكم الأخير.

## Q108. Why return 404 and not 403 for someone else's clip?

**Answer:**
A 403 tells the caller "this id exists but is not yours", which lets someone probe which ids exist. The repository query looks up the clip by id AND owner id (taken from the token, never from the request), so another user's clip and a missing clip give the same empty result and the same 404 `CLIP_NOT_FOUND`. The ids are random UUIDs as well, so they cannot be guessed in order. A test checks both cases return identical responses.

**ملاحظة:** الاستعلام بيدوّر بالـ id وصاحب الـ clip مع بعض، فالـ clip بتاع غيرك شكله زي clip مش موجود.

## Q109. Why shrink the reservation after the upload, and how big should the estimate be?

**Answer:**
Before the file is read we only know the worst case (the maximum result size, 30 MB), so that is what is reserved; keeping it would stop a user from having more than about three clips even for 10-second files. After ffprobe gives the real duration, the reservation becomes the expected size of the MP3 result (192 kbps is 24,000 bytes per second) plus 256 KB of headroom, never above the maximum. The estimate is an upper bound for the standard output, so the later edit cannot exceed what was counted. The cost is that the source file is not counted while it waits; that is recorded as a limitation with the sweep that removes unedited uploads.

**ملاحظة:** الحجز الكبير مؤقت. بعد ما نعرف المدة بنصغّره لحجم النتيجة المتوقع، فالمستخدم يقدر يرفع أكتر.

## Q110. How does HTTP Range work, and how do you serve it without reading the whole file?

**Answer:**
The server announces `Accept-Ranges: bytes`. A player that wants to seek sends `Range: bytes=start-end`. If the range is valid the server answers 206 Partial Content with `Content-Range: bytes start-end/total` and only those bytes. `bytes=1000-` means "to the end", `bytes=-500` means "the last 500 bytes". A start past the end of the file gives 416 with `Content-Range: bytes */total`. I support one range and answer 200 with the whole file for several ranges or an unreadable header, which the HTTP rules allow. The bytes come from the storage's ranged read (a `Range` header against R2, a seek on a local file), written to the response through a fixed buffer by a `StreamingResponseBody`, so memory does not depend on the file size.

**ملاحظة:** الـ 206 للمدى الصحيح، والـ 416 لو البداية بره الملف. والقراءة من الـ storage بالمدى بس، من غير ما نحمّل الملف.

## Q111. Why must a streaming download not hold a database connection, and how do you make sure?

**Answer:**
A download can take minutes on a slow phone. A pool of 5 connections would be exhausted by 5 slow downloads and the whole API would stop. So the clip is read in a short read-only transaction (ownership, state, range decision) that ends before the first byte is sent, `open-in-view` is off so nothing keeps the session open afterwards, and the streaming code only talks to storage. The decision (a small `Plan` record) is the only thing passed from the database step to the streaming step.

**ملاحظة:** التحميل البطيء ما ينفعش يمسك connection. بنقرا بيانات الـ clip ونقفل الـ transaction قبل أول بايت.

## Q112. A streamed download returned fine in the test but logged "response is already committed". What was wrong?

**Answer:**
A `StreamingResponseBody` runs in an async dispatch: the request is dispatched again after the controller returns, and Spring Security checks authorization again. My JWT filter extends `OncePerRequestFilter`, which skips async dispatches by default, so the second check saw an anonymous user and denied access after the response had already been sent (a truncated body for the client, an error in the log). The fix is to make the filter run on the async dispatch too (`shouldNotFilterAsyncDispatch()` returns false). MockMvc did not show it because it does not run the async dispatch; only a test against a real Tomcat did, which is why the download tests use a real port.

**ملاحظة:** الـ streaming بيعمل dispatch تاني، والفلتر بتاعنا كان بيتخطاه. وMockMvc ما بيوريش المشكلة دي، فاستخدمنا سيرفر حقيقي.

## Q113. Why delete in three steps, and what if the server dies in the middle?

**Answer:**
Step 1 (short transaction): check the owner and the state, mark the clip DELETED and set its quota to 0, so it disappears from lists and stops costing quota at once. Step 2 (no transaction): delete the objects from storage. Step 3: delete the row. A crash after step 1 leaves a hidden DELETED row that still knows its object keys, so a sweep can finish the job later; a crash before step 1 changes nothing. If storage fails in step 2 the user still gets a success (the clip is gone from their point of view) and the row is kept for the sweep. Deleting the files first would be worse: a crash would leave a clip that looks alive but has no file. Clips with work in progress (uploading, queued, processing) are refused with 409 `CLIP_BUSY`.

**ملاحظة:** نخفي الـ clip ونحرر الحصة الأول، وبعدين نمسح الملفات، وبعدين الصف. لو وقع في النص الـ sweep يكمّل.

## Q114. How do you return a success message in the user's language, and why also a code?

**Answer:**
Errors already use a message key and the language picked from `Accept-Language`. The delete answer reuses that: a small `ApiMessages` component resolves a key (`message.clipDeleted`) with the request's locale and returns `{code: "CLIP_DELETED", message: "..."}` with status 200. The code never changes and is what the frontend compares; the message is text to show. A 204 with no body would have worked for a program, but a person using the app expects to see a confirmation in their language.

**ملاحظة:** الـ code ثابت للبرنامج، والـ message بلغة المستخدم عشان يشوف تأكيد. نفس نظام رسائل الأخطاء.

## Q115. Why is the job queue a PostgreSQL table and not Redis or RabbitMQ?

**Answer:**
Three reasons, none of them "it is simpler". First, atomicity: starting an edit changes the clip (UPLOADED to QUEUED) and creates the job, and these two must happen together or not at all. In one database that is one transaction; with a separate broker it is a dual write, and a crash between the two leaves a queued clip with no job, or a job for a clip that was never queued (the cure is an outbox, which is more machinery). Second, durability: PostgreSQL writes to disk with strong guarantees, while Redis keeps data in memory, so a restart can lose queued jobs unless persistence is tuned, and even then there are small windows. Third, operations: no extra service to host, pay for, secure and monitor on a free tier. The cost is speed (a table is slower than Redis, and polling has a price), which does not matter at a few jobs a day. The queue sits behind a `JobQueue` class, so it can be replaced if the load grows. Redis is a good fit for other things, for example rate limiting counters.

**ملاحظة:** الداتابيز بتخلّينا نحدّث الـ clip ونسجّل الـ job في transaction واحدة، وبتحفظ على القرص. Redis أسرع بس في الذاكرة وبيفصل الاتنين. وبما إن الحمل صغير، الداتابيز كفاية ونقدر نبدّلها بعدين.

## Q116. How do you make sure two workers never take the same job?

**Answer:**
The claim is one short transaction with `SELECT ... WHERE state='QUEUED' AND run_after <= now ORDER BY run_after, id LIMIT 1 FOR UPDATE SKIP LOCKED`, then an update to PROCESSING. `FOR UPDATE` locks the chosen row, so no other transaction can take it. `SKIP LOCKED` makes other workers skip rows that are locked instead of waiting, so each one gets a different job and nobody blocks. I tested both parts separately with mutations: without any lock a four-thread test takes jobs twice, and with a plain `FOR UPDATE` a second worker waits for the first one's open transaction (a test that holds a claim open and expects the other worker to get another job within 5 seconds fails). Plain `FOR UPDATE` alone is still correct but serializes the workers.

**ملاحظة:** FOR UPDATE بيقفل الصف، وSKIP LOCKED بيخلّي الباقيين يتخطّوه بدل ما يستنّوا. جرّبنا الاتنين بإزالة كل واحد ورأينا الاختبار بيفشل.

## Q117. A user double-clicks "start". How do you prevent two jobs for one clip?

**Answer:**
Three layers. The service checks that the clip is UPLOADED (a quick, friendly error). Updating the clip uses its `@Version`, so two concurrent submits cannot both change the same version: one fails and becomes a 409. And the database has a partial unique index, `UNIQUE (clip_id) WHERE state IN ('QUEUED','PROCESSING')`, which refuses a second active job whatever the code does; finished jobs do not count, so a clip can be edited again later. A test starts six threads at the same instant and asserts exactly one job exists, repeated ten times, because a race that passes once proves little.

**ملاحظة:** فحص في الكود، و@Version، وunique index جزئي في الداتابيز. الأخير هو الضمان الحقيقي.

## Q118. What does `@TransactionalEventListener(AFTER_COMMIT)` give you here?

**Answer:**
After a job is saved the application publishes `JobQueued`, and the poller that starts the work will listen to it. A plain event listener runs immediately, inside the transaction: it could wake the worker before the job is committed (the worker finds nothing) or for a job that is later rolled back. With `AFTER_COMMIT` the listener runs only after the data is really saved, and never if the transaction rolls back. It also means no code asks the database every second, which matters on a serverless database that bills compute time while awake; a slow fallback poll covers a lost event. A test enqueues inside a transaction that then fails and asserts that no event was heard.

**ملاحظة:** الإشارة بتتبعت بعد الـ commit بس، فالـ thread ما يصحاش على job لسه ما اتحفظش.

## Q119. Two requests change the same row at once (a delete and an enqueue). How do you stop a deleted clip from having a job?

**Answer:**
The clip row has a `@Version` column (optimistic locking). Both transactions read version 0 and try to write; the second `UPDATE ... WHERE version = 0` matches no row after the first commits, so Hibernate throws an optimistic locking failure and that request becomes a 409. No explicit lock is needed, and nobody waits. The test runs a delete and an enqueue together ten times and asserts that the final state is consistent: either the clip is QUEUED with its job, or the clip is gone or hidden with no job. Optimistic locking suits conflicts that are rare; for frequent ones (the quota counter) I use a pessimistic lock instead.

**ملاحظة:** الـ version بيخلّي التاني يفشل بدل ما يكتب فوق الأول. مناسب للتعارض النادر، وللتعارض الكتير بنستخدم lock حقيقي.

## Q120. Why a semaphore in front of a bounded executor, instead of just a queue?

**Answer:**
The jobs already have a durable queue: the database table. An in-memory queue in front of the thread pool would be a second copy of the truth, and its contents would be lost when the process dies, while the database says PROCESSING. So the application takes a permit BEFORE it claims a job, and a job is claimed only when a thread is free. The rest stay QUEUED in PostgreSQL, where other instances, restarts and recovery can see them. The semaphore size equals the thread count. (I first used a `SynchronousQueue` and removed it: a permit is released just before the thread returns to the pool, so a hand-over in that instant would be rejected.)

**ملاحظة:** الطابور الحقيقي هو الجدول. الـ permit بيمنع التطبيق إنه يمسك شغل أكتر من اللي يقدر ينفّذه، والباقي يستنى في الداتابيز.

## Q121. What is fencing, and why does the completion UPDATE need `locked_by` and `attempts`?

**Answer:**
A run can be slow, and the system may decide it is dead and give the job to another run. When the slow one finally finishes, it must not overwrite the newer owner's work. The completion is `UPDATE ... WHERE id=? AND state='PROCESSING' AND locked_by=? AND attempts=?`; if the job changed hands, it matches 0 rows, the run knows it is stale, deletes the file it uploaded, and logs a warning. This is the same idea as a fencing token in distributed locks: the token (here worker id plus attempt number) is checked at the moment of the write. I proved it by removing the condition and watching the test fail.

**ملاحظة:** النتيجة القديمة بتتجاهل لو الـ job اتسلّم لحد تاني، لأن الـ UPDATE بيرجّع 0 صفوف.

## Q122. How do you prove no database connection is held while a long task runs?

**Answer:**
The handler has no `@Transactional`; each database step is a short call on a separate bean. In the test the fake engine blocks, and while it is blocked the test reads Hikari's `getActiveConnections()` and asserts it is 0. Holding a connection for minutes would starve a pool of five connections and freeze the whole API. The same rule applies to any slow call (FFmpeg, HTTP, storage upload).

**ملاحظة:** الاختبار بيوقّف المحرّك وبيقيس الـ connections النشطة من Hikari، لازم تكون صفر.

## Q123. Why does the AFTER_COMMIT listener hand the work to another thread?

**Answer:**
During the `AFTER_COMMIT` phase the finished transaction's resources are still bound to the thread. A `@Transactional` method called directly from the listener joins that already-completed transaction and its changes are never committed. So the listener only wakes a separate poller thread, which has no transaction bound and starts clean ones. The wake-up queue holds one pending request: many events are covered by one drain.

**ملاحظة:** الـ listener بيصحّي thread تانية بدل ما يكلم الداتابيز مباشرة، عشان الـ transaction القديمة لسه مربوطة بالـ thread.

## Q124. How do you test code that calls an external program like FFmpeg?

**Answer:**
Three layers. (1) A pure function builds the argument list, so a plain unit test checks the exact command with no process. (2) The engine's decisions (timeout, non-zero exit, wrong output) are tested with a mocked `ProcessExecutor` and a mocked probe, so they run everywhere in milliseconds. (3) A few tests run the real program on tiny fixture files and check the result with a different tool (ffprobe), not with our own code; they are tagged, skipped locally if the program is missing, and mandatory in CI (`REQUIRE_FFMPEG=true`) so a silent skip cannot hide a broken pipeline. One end-to-end test goes through queue, runner, FFmpeg, storage and database.

**ملاحظة:** دالة نقية للأمر، وmock للقرارات، واختبارات قليلة بـ FFmpeg حقيقي على ملفات صغيرة، وفي الـ CI إلزامية.

## Q125. Why not let the user choose FFmpeg options?

**Answer:**
Anything a user controls and that reaches a command line is an injection risk: FFmpeg can read other files, open network URLs or write anywhere (`-i http://...`, `-f`, output paths). So no user text enters the argument list at all: only fixed flags, numbers from a validated model, and paths the server created. The list is passed as separate arguments to `ProcessBuilder`, never through a shell, so even an odd file name cannot add an option. A test with a hostile-looking path checks it stays one argument. The features users want (trim, fade) are typed operations that the server turns into flags.

**ملاحظة:** مفيش نص من المستخدم بيوصل للأمر. اللي بيحدد الأمر هو السيرفر بس.

## Q126. Why verify the output with ffprobe after FFmpeg succeeds?

**Answer:**
Exit code 0 means FFmpeg thinks it finished, not that the file is what we promised. A damaged source can decode only partly and still exit 0, giving a file that is much shorter. So the engine probes the result and requires mp3, 44.1 kHz, stereo and a duration within one second of the source; otherwise the job fails with `OUTPUT_INVALID` instead of delivering a truncated file as DONE. The size is checked against the configured limit before upload, so an oversized result never reaches storage.

**ملاحظة:** exit code صفر مش ضمان. بنفحص النتيجة بنفسنا قبل ما نقول DONE.

## Q127. How do you model a list of different operations in JSON, and what went wrong for you?

**Answer:**
A sealed interface `Operation` with records (`Trim`) and Jackson's `@JsonTypeInfo(property="type")` plus `@JsonSubTypes`. The set of kinds is closed in the code, so an unknown `type` is a 400 and no free text can reach FFmpeg. The bug I hit: serializing a `List<Operation>` with `writeValueAsString(list)` wrote `[{"startMs":..}]` without the `type` field, because generics are erased at run time and Jackson sees the elements as unknown objects; reading it back would have failed. A test that checked the stored JSON caught it. The fix is to give the element type explicitly, `writerFor(new TypeReference<List<Operation>>(){})`. The JSON is stored in a `jsonb` column with an `ops_version` so the shape can change later.

**ملاحظة:** النوع بيضيع وقت التشغيل مع الـ generics، فلازم نقول لـ Jackson نوع العنصر صراحة عند الكتابة.

## Q128. Why does an edit endpoint return 202 and not 200?

**Answer:**
202 Accepted means "I took the request and will do it", which is true: the work is only queued. The response carries the clip in state `QUEUED`, and the client polls `GET /clips/{id}` until `DONE` or `FAILED`. Returning 200 or 201 would suggest the result exists. The state machine, not the status code, tells the client what happens next.

**ملاحظة:** 202 يعني "استلمت وهنفّذ"، مش "خلص".

## Q129. Why does re-encoding an MP3 lose quality, and how do you avoid it when trimming?

**Answer:**
MP3 is lossy: the first encoding threw information away. A normal trim decodes to raw audio, cuts, and encodes again, which discards a little more each time. When the source is already our standard MP3 and the only operation is a trim, FFmpeg can cut the compressed data without decoding (`-c copy`): no loss, and much faster. The price is that the cut falls on a frame boundary, about 26 ms. Any other operation (speed, fade) needs the audio decoded, so it re-encodes. I proved copy mode by checking that a chunk of the result's bytes appears unchanged inside the source, and that the same trim with encoding does not.

**ملاحظة:** القص بالنسخ مش بيفك الضغط، فمفيش فقدان. بنثبته بإن بايتات الناتج موجودة زي ما هي في الأصل.

## Q130. A user edits a finished clip and the edit fails. What do they get?

**Answer:**
The earlier result. The source of the second edit is the first result, and it is deleted only after the new result is saved; if the job fails, the clip returns to DONE with the old output and records the error code. Making a failure destroy the user's work would be a data-loss bug, so a test fails the second edit and asserts the old file still exists and the clip is DONE. During the job the quota reserves the old size plus room for the new result, checked under the same user-row lock as an upload, so two edits cannot both squeeze in.

**ملاحظة:** الناتج القديم ما بيتمسحش إلا بعد ما الجديد يتحفظ. لو التعديل فشل المستخدم ما يخسرش شغله.

## Q131. Where do you validate the operations, and why before queueing?

**Answer:**
In a pure `OperationValidator` called inside the enqueue transaction, against the clip's current length (the source length, or the previous result's length). A bad range is a 422 with a named rule (`EDIT_INVALID_RANGE`, `EDIT_TOO_SHORT`, ...) and nothing is queued, so the user gets the answer at once instead of a job that fails minutes later. The same numbers are the only user-controlled values that reach the FFmpeg command, which is why they are checked as `0 <= start < end <= length` including extreme values like `Long.MAX_VALUE`. The engine checks the result again, because input validation does not prove what FFmpeg produced.

**ملاحظة:** نرفض الطلب الغلط فورًا بدل ما نكتشفه بعد دقايق في الـ job.

## Q132. How do you decide whether a failed job should be retried?

**Answer:**
By classifying the error, not the exception type. A permanent error (damaged input, a wrong result, a missing source) gives the same outcome every time, so retrying only wastes CPU: FAILED at once. A transient error (storage hiccup, process killed for memory, unknown) can pass later: retry with back-off up to `max_attempts`. A timeout is a middle case: one retry, because the same file will probably be slow again. Unclassified codes default to transient, because a wasted retry is cheap and a wrongly final failure loses the user's work. The decision is a pure class (`JobFailurePolicy`) with a table test, separate from the code that touches the database.

**ملاحظة:** الخطأ الدايم مفيش فايدة من إعادته، والمؤقت نعيده بتأخير. وأي كود مش متصنّف نعامله كمؤقت.

## Q133. Why exponential back-off, and how do you test it without waiting?

**Answer:**
Retrying immediately hits a struggling dependency again at once, and on a 0.1 CPU host it competes with real work. Growing delays (30 s, 2 min, 10 min) give transient problems time to clear. The due time is stored in the row (`run_after`) and the claim query only takes rows whose `run_after <= now`, with the time from an injectable clock. A test asserts the stored delay, then moves `run_after` into the past with SQL and runs the next attempt, so no test sleeps. One test with 1-second delays proves that the runner wakes up at the due time by itself.

**ملاحظة:** التأخير متخزّن في الداتابيز، والاختبار بيحرّكه بـ SQL بدل ما ينام.

## Q134. A retry timer is in memory. What if the application restarts?

**Answer:**
The row is the source of truth: the job is QUEUED with a `run_after`. The in-memory timer only makes the wake-up exact. After a restart there is no timer, but the runner polls once at startup and on a slow safety poll, and finds every due job. So a restart can delay a retry, never lose it. This is a general rule: use memory for speed and the database for correctness.

**ملاحظة:** الـ timer في الذاكرة بس لتسريع الإيقاظ، والحقيقة كلها في الداتابيز.

## Q135. Why re-check the quota when a user retries a FAILED clip?

**Answer:**
A failed clip counts 0 bytes, so its space was released. Between the failure and the retry the user may have uploaded other files and used the room. Retrying without a check would let the account pass its limit. So the retry reserves room again under the same user-row lock as an upload, and answers 409 `QUOTA_EXCEEDED` if there is none; the clip stays FAILED. A test mutation that removes the check makes this test fail.

**ملاحظة:** الـ clip الفاشل حصته صفر، فلازم نفحص الحصة من جديد قبل ما نرجّعه للطابور.

## Q136. How do you make a scheduled task safe after the server was down?

**Answer:**
Every query says "everything that is due" (older than a limit, in a given state), never "since the last run". A late or skipped run then gives the same result as an on-time one, and a run at startup catches up. Each item is handled in its own transaction, batches are limited, and an exception in one item or one task is caught and recorded (`job_runs`) so it cannot stop the others. On a free host that sleeps this is not an edge case but the normal case.

**ملاحظة:** الاستعلام "كل اللي استحق" مش "من آخر مرة"، فالتأخير ما يفرقش.

## Q137. How do you recover a job whose worker died?

**Answer:**
Two signals. At startup, a PROCESSING job locked by a different boot id cannot be running (assuming one instance), so it is re-queued at once. While running, a job locked for longer than the time limit plus a margin is treated as lost. Recovery goes through the same failure policy as any failure, with a lost run counted as an attempt, so a job that kills the process every time ends FAILED instead of looping (a poison pill). The update is fenced by lock holder and attempt number, so a slow job that finishes later cannot overwrite the decision.

**ملاحظة:** الـ job الضايع بيتحسب محاولة، فالـ job اللي بيقتل التطبيق كل مرة بينتهي FAILED.

## Q138. How do you delete files and rows safely when a crash can happen between the two steps?

**Answer:**
Order and markers. First a guarded UPDATE moves the row to DELETED (`WHERE state = expected`), so a user action that changed the state first wins and nothing is deleted. Then the objects are deleted (a missing one is fine), then the row. A crash or a storage error leaves a DELETED row with keys, which the next sweep finishes. The same idea for the source file after a successful edit: its key stays on the row until the object is really deleted, so the key is the marker for the retry. No database transaction spans the storage call.

**ملاحظة:** الصف هو العلامة: بنمسح الملف الأول وبعدين الصف، وأي توقف بينهم بيكمّله الـ sweep.

## Q139. Why record each scheduled task's last result in a table?

**Answer:**
"Did it run while the host was asleep?" must have an answer without reading logs. `job_runs` has one row per task, overwritten with an upsert: last run time, OK or FAILED, a short detail (counts or an exception class, never user data). The recorder also catches the task's exception, so one failing task cannot kill the scheduler thread or the others.

**ملاحظة:** جدول صغير بيجاوب "اشتغلت ولا لأ" من غير ما نفتح اللوج.

## Q140. What is MDC and why must it be cleaned in a `finally`?

**Answer:**
MDC (mapped diagnostic context) is a per-thread map that the logging framework adds to every log line, so `requestId`, `userId` or `jobId` appear without being passed to each `log` call. Servers reuse threads, so a value left in the map would appear in the next request's lines (a wrong user id in a log is worse than none). Put the value in, run the work in `try`, remove it in `finally`. For work moved to another thread the values must be copied, or set again there.

**ملاحظة:** الـ MDC بيعيش على الـ thread، والـ threads بتتعاد استخدامها، فلازم نمسحه في `finally`.

## Q141. Why log JSON in production and text in development?

**Answer:**
A log service searches fields (`jobId=12`, `status>=500`), not sentences. One JSON object per line gives fields, keeps a stack trace in one field instead of many lines, and carries the MDC ids. A person reading a terminal in development prefers plain text. Spring Boot's structured logging switches format by one property per profile, with no custom encoder.

**ملاحظة:** JSON للسيرفر (بحث بالحقول)، ونص عادي للمطوّر.

## Q142. Should a failing storage make the health check DOWN?

**Answer:**
Not the main one. The platform restarts a service whose liveness check fails, and a storage outage is not fixed by a restart: it would only add downtime. So the main health depends on what a restart can fix (the database connection here), while ffmpeg and storage report a separate DEGRADED status in their own group that ranks below UP in the main aggregation and is read by a person or a monitor. Also cache expensive checks (storage for 60 s, ffmpeg once), because every R2 call is counted and the keep-alive pings often.

**ملاحظة:** الـ health الأساسي بيعتمد على اللي الـ restart يصلحه بس.

## Q143. How do you prove that logs contain no secrets?

**Answer:**
By a test, not by reading code once. Run the real flows (register, verify, login with a right and a wrong password, refresh and refresh reuse, a broken bearer token, password reset) with every logger at DEBUG, capture all events including exception messages and MDC, and assert that none of a list of known secret values (passwords, access and refresh tokens, mail tokens, the e-mail address) appears. This test found a real leak: Hibernate at DEBUG prints entities with the password hash. The fix is to pin that logger at INFO, and the test keeps guarding it.

**ملاحظة:** الاختبار لقى تسريب فعلي: Hibernate على DEBUG بيطبع الـ password hash.

## Q144. What do you use ArchUnit for, and what did it find?

**Answer:**
ArchUnit turns architecture decisions into unit tests that read the compiled classes: which package may depend on which, no cycles between features, controllers never touch repositories or entities, only the clip feature and the job code may use the clip repository (the guard against loading another user's clip by id), no field injection, no `System.out`. A broken rule fails the build and names the class. The first run found a real violation: `MeController` used `UserRepository` directly, so I added a `MeService`. Rules protect the structure after the people who agreed on it forget it.

**ملاحظة:** القواعد المعمارية بتتحوّل لاختبارات، وأول تشغيل لقى `MeController` بيكلّم الـ repository مباشرة.

## Q145. What do you check in a Dockerfile, and how?

**Answer:**
Two levels. Static checks as a unit test on the text: explicit non-`latest` tags, a JRE runtime image (no compiler), a non-root `USER` before `ENTRYPOINT`, no secret names in `ENV` or `ARG`, exec-form entrypoint (so the JVM gets the stop signal), a bounded heap for a small host, and a `.dockerignore` that keeps `.env` and `.git` out of the build context. And a real build in CI that runs `ffmpeg -version` and checks the user id inside the image. Static checks are fast and catch the silent mistakes; the build catches what only a build can.

**ملاحظة:** فحص نصّي سريع للأخطاء الصامتة، وبناء حقيقي في الـ CI لباقي المشاكل.

## Q146. Why must both language files have the same placeholders?

**Answer:**
A message such as "Must be at least {0} characters" is filled with a value at run time. If the Arabic text lost or misnumbered a placeholder, the user would see a message without the number, and no exception would warn anyone. A test compares the placeholder sets key by key, also checks that Arabic values contain Arabic letters and English ones do not (a copy-paste of the wrong language), and that no key is defined twice (a duplicate silently wins).

**ملاحظة:** الرسالة الناقصة ما بترميش exception، فالاختبار هو اللي بيكشفها.

## Q147. The user sends several audio operations in any order. How do you apply them?

**Answer:**
In one fixed order that the server owns (trim, speed, fade, volume, normalize), whatever order the request had. The result must not depend on how the client built the list, and the order matters in audio: a fade-out time counts from the end of the result AFTER the speed change; a volume boost before a loudness normalize is pointless. The validation uses the same order, so the length it computes (trim, then speed) is the length the fade is checked against. A unit test builds the filter chain from a list and from its reverse and asserts the same string. Each kind may appear once, to avoid unclear meaning.

**ملاحظة:** الترتيب بيحدده السيرفر مش المستخدم، وكل عملية بتتحسب على ناتج اللي قبلها.

## Q148. How do you stop a user from sending arbitrary FFmpeg options?

**Answer:**
The request is a closed (sealed) set of record types, picked by a JSON `type`; anything else is a 400. Only numbers reach FFmpeg, and each number is validated (finite, inside a range) and written by the server with a fixed format and no locale, as one argument per list entry, never through a shell. No text from the user (title, file name) is ever put in the command. The command builder is a pure function, so a unit test checks the exact arguments, including that numbers are formatted with a dot under an Arabic locale.

**ملاحظة:** المستخدم بيبعت أرقام بس، والسيرفر هو اللي بيكتب الأمر.

## Q149. How do you test audio effects without listening to them?

**Answer:**
Measure the result with a tool that is not your own code. For length: ffprobe. For level: FFmpeg's `volumedetect` on a time slice. A fade-in is tested by comparing the first 150 ms of the result with the same part of an unfaded render (at least 10 dB quieter) while the middle stays within 2 dB. Volume +6 dB should move the mean level by about 6. Speed 2.0 should halve the length. These are tolerance checks, because encoders are not exact. What the tests cannot judge (does it sound good) is left to a listening step in the manual test plan.

**ملاحظة:** بنقيس النتيجة بأداة تانية (ffprobe وvolumedetect)، والسمع الحقيقي في الاختبار اليدوي.

## Q150. A bug your tests missed was found by running real audio. What was it, and what did you change?

**Answer:**
A trim followed by a slow-down returned a result that was too long. The cut was written as output options (`-ss`, `-t` after `-i`), and an output `-t` limits the length AFTER the filters, so with a speed change the cut no longer meant "this part of the source". My earlier test passed by accident: the fixture was short and my tolerance was one second. The fixes: with a filter the cut is moved BEFORE the input so it happens before the filters; the engine's length check is tightened to the larger of 500 ms and 3 percent of the expected length; and two regression tests use a slow-down with a shorter cut, where the wrong command gives half the expected length. Lesson: a loose tolerance hides bugs, and real data finds what small fixtures do not.

**ملاحظة:** التسامح الواسع في الاختبار أخفى الغلطة، والملف الحقيقي هو اللي كشفها.

## Q151. How do you delete a user and all their data when part of it is in object storage?

**Answer:**
The database cascade (`ON DELETE CASCADE`) removes rows but knows nothing about files, and once the user row is gone the file keys are gone with it. So the order is: (1) close the account in one short transaction (status DELETING, all refresh tokens revoked), (2) delete the files with no transaction open, (3) delete the user row and let the cascade remove the rest. If the server stops between steps, the account stays DELETING and a recovery job finishes it, because every step is safe to repeat (deleting a missing object is not an error). A mutation test that deletes the row first fails, which proves the order matters.

**ملاحظة:** نقفل الحساب، نمسح الملفات، وبعدين الصف. لو وقع النص، الـ recovery يكمّل.

## Q152. Why does the user module define an interface that the clip module implements?

**Answer:**
The account deletion lives in identity and must erase data that belongs to clips, but identity must not know clip classes (an ArchUnit rule forbids it, and a cycle would appear). So `user` defines `AccountDataEraser`, `clip` implements it as a Spring bean, and the deletion service receives `List<AccountDataEraser>`. A future feature (for example separated stems) adds its own implementation and nothing in identity changes. This is the Dependency Inversion Principle: the arrow in the source code points opposite to the call.

**ملاحظة:** الواجهة في user والتنفيذ في clip، فالـ identity ما تعرفش clip.

## Q153. What confirmation do you ask for a destructive action, and what does it really protect from?

**Answer:**
For an account with a password: the current password, checked on the server. For a Google-only account (no password here): its e-mail address, which the page shows ready to copy, like GitHub's repository name. The e-mail only protects from a mistaken click: whoever holds the access token can read it. The password protects a stolen token better, but wrong guesses are not rate-limited yet. Both limits are written down (L80, L81). The check is on the server, because a check only in JavaScript is skipped by anyone using curl.

**ملاحظة:** تأكيد الإيميل يحمي من الضغط بالغلط، مش من التوكن المسروق.

## Q154. How do you support right-to-left languages without a second stylesheet?

**Answer:**
Put the language and the direction on the `<html>` element (`lang` and `dir`) and write CSS with logical properties (`margin-inline-start`, `inset-inline`, `text-align: start`) instead of left and right. The browser then mirrors the layout by itself. Exceptions are decided on purpose: a waveform and a brand word stay left to right because time and a name do not mirror. A test switches the language and checks `dir`, the translated text and the saved choice.

**ملاحظة:** نكتب CSS بخصائص منطقية (start/end) فالمتصفح يعكس لوحده.

## Q155. What belongs in `shared/` and what in a feature?

**Answer:**
Features are vertical slices (landing, auth, clips). A feature may use `shared/` but not another feature, and `shared/` knows nobody above it. If two features need the same thing, it moves down to `shared/`. The rule is not left to discipline: dependency-cruiser fails the build on a feature importing a feature, on `shared` importing a feature, and on cycles. I proved the rule by planting both violations and seeing the build fail.

**ملاحظة:** الميزة تستخدم shared بس، والقاعدة بتتفحص آليًا.

## Q156. How do you keep animations from hurting accessibility and performance?

**Answer:**
Animate only `transform` and `opacity` (the browser does them on the graphics card without re-layout), keep the number of moving elements small, and honour `prefers-reduced-motion`: a global CSS rule shortens all animations and the motion components render plainly when the media query matches. Decorative animation is hidden from screen readers (`aria-hidden`), and the animated brand word has one `aria-label`. What I did not do is measure on a weak phone, and that is written down as a limitation.

**ملاحظة:** الحركة بـ transform وopacity بس، ومع احترام إعداد تقليل الحركة.

## Q157. Where do you keep the access token in a single-page app, and how does the user stay signed in after a reload?

**Answer:**
The access token (short lived, 15 minutes) stays in a JavaScript variable only, never in `localStorage` or a readable cookie, so injected script cannot read it later. The long-lived refresh token is an `HttpOnly` cookie that script cannot read at all. On page load the app calls `POST /auth/refresh`: the browser sends the cookie, and the answer carries a new access token. The cost is one extra request at load; the gain is that XSS cannot steal a stored token.

**ملاحظة:** الـ access token في متغير في الذاكرة بس، والـ refresh في كوكي HttpOnly، وعند فتح الصفحة بنجدد.

## Q158. What is a single-flight refresh and why does rotation need it?

**Answer:**
When several requests fail with 401 at the same moment, they must share one refresh call. With rotation every refresh invalidates the old refresh token, so a second parallel refresh would present a token that was just used, which the server reads as theft and revokes the whole session. The client keeps one in-flight promise and every waiting request awaits it, then repeats once with the new token. It also repeats only once, so a request that is still 401 does not loop.

**ملاحظة:** طلبات كتير فشلت مع بعض تستنى تجديد واحد، وإلا السيرفر يفتكرها سرقة.

## Q159. What is an open redirect and how do you prevent it after sign-in?

**Answer:**
If the page sends the user to a "from" address taken from the request, an attacker can craft a link that signs the victim in and then sends them to a phishing site. Accept only paths inside your own site: it must start with `/`, but not `//` (a protocol-relative address) and not contain a backslash or control characters, otherwise use a fixed default. Test it with `//evil.com`, `/\evil.com`, `https://evil.com` and `javascript:`.

**ملاحظة:** نقبل مسار داخلي بس، ونرفض `//` والرابط الكامل.

## Q160. Why put a one-time token after `#` in an e-mailed link instead of `?token=`?

**Answer:**
The part after `#` (the fragment) is never sent to the server, so it does not appear in access logs, proxy logs or the `Referer` header. The page reads it with JavaScript, sends it in a POST body, and removes it from the address bar with `history.replaceState`. A single-use link also must not be consumed twice: in development React runs effects twice, so the call is guarded with a ref.

**ملاحظة:** الـ fragment ما بيروحش للسيرفر ولا اللوج، والصفحة بتقراه وتشيله.

## Q161. How does "remember me" work with a refresh-token cookie?

**Answer:**
Checked: the cookie has `Max-Age=14 days` and the database row expires in 14 days. Not checked: the cookie has no `Max-Age` (a session cookie, dropped when the browser closes) and the database row expires in 12 hours, because some browsers restore session cookies. The choice is stored on the token (a `persistent` column) and every rotation keeps it. A missing field means "not remembered", the safer default.

**ملاحظة:** من غير تذكّرني الكوكي بيروح مع المتصفح، وفي سقف 12 ساعة في الداتابيز.

## Q162. Why is the sign-up answer the same for a new e-mail and an existing one, and what does the form do with it?

**Answer:**
A different answer would tell anyone which e-mail addresses have accounts (account enumeration). The API answers `VERIFICATION_PENDING` in both cases and tells the real owner by e-mail. The form therefore always shows "check your e-mail" and never says "this address is taken". Login does the same with one message for a wrong e-mail or a wrong password.

**ملاحظة:** نفس الرد دايمًا عشان محدش يعرف مين مسجّل.

## Q163. Why use XMLHttpRequest for a file upload when fetch exists?

**Answer:**
`fetch` cannot report how much of the request body was sent, so there is no upload progress bar. `XMLHttpRequest` has `upload.onprogress`. The price is that it does not go through the shared API client, so token renewal must be repeated for it: on a 401 (which the server returns before reading the body, so it costs almost nothing) renew once and send again.

**ملاحظة:** fetch ما بيدّيش تقدّم الرفع، فنستخدم XHR ونعيد منطق تجديد الـ token.

## Q164. Polling, WebSocket or SSE for job status?

**Answer:**
Polling here: a few users, a job that lasts seconds, and it works through every proxy and the free host with no extra server state. The client asks again every 2 s (slowing to 8 s) only while a clip is busy and the tab is visible, and stops when nothing is active. WebSockets or SSE push updates sooner and save requests, but need long-lived connections that a sleeping free server and a rewrite proxy handle badly. Revisit if users grow.

**ملاحظة:** polling بسيط وكفاية، بيقف لما مفيش شغل ولما التاب مخفي.

## Q165. How do you play a file that needs an Authorization header in an audio tag?

**Answer:**
An `<audio src>` request cannot carry a bearer token. Fetch the file with the API client, turn the response into a `Blob`, make an object URL with `URL.createObjectURL`, and give that to the player. Release it with `URL.revokeObjectURL` when the player goes away, or the file stays in memory. The cost is that the whole file is loaded first (acceptable for small clips). The alternative is a short-lived signed URL.

**ملاحظة:** نجيب الملف بـ fetch ونحوله blob ونفكه بعد الاستخدام.

## Q166. Why validate the file in the browser if the server validates it too?

**Answer:**
The browser check gives an answer at once instead of after sending 150 MB. It is not security: anyone can skip it, and a renamed file passes it. The server stays the authority (extension, first bytes, ffprobe, limits), and its translated message is shown if it disagrees.

**ملاحظة:** التحقق في المتصفح للسرعة بس، والسيرفر هو الحكم.

## Q167. How does the quota stay honest with uploads in progress?

**Answer:**
The server reserves room when the upload starts, so the quota counts uploads that are still running; a second upload cannot push the account over the limit. The page shows those numbers from the list endpoint, warns in words (not colour alone) near the limit, and refreshes the list after a failed upload because a reservation may have been released.

**ملاحظة:** السيرفر بيحجز المساحة وقت الرفع، والواجهة بتحدّث الأرقام بعد الفشل.

## Q168. Do password composition rules make passwords safer?

**Answer:**
Partly. They block the weakest choices, but people satisfy them predictably (`Password1!`), and NIST SP 800-63B recommends length, a check against leaked-password lists and no forced composition. We use both: a length of 10 to 72 characters, four character kinds and English-only characters (the owner's choices; English-only also removes the bcrypt 72-byte trap, since one character is one byte), shown live on the page with a tick per rule so the user always knows what is missing, and the server enforces the same rules because the browser check can be skipped. Checking against breached passwords is a later improvement.

**ملاحظة:** الشروط بتمنع الأضعف بس، والسيرفر لازم يفرضها هو كمان مش الواجهة بس.


## Q169. Why keep the edit rules in a pure module instead of inside the React component?

**Answer:**
Because the rules (what the request looks like, how long the result will be, which combinations are refused) have nothing to do with the screen. In `editModel.ts` they are plain functions of one `Draft` object, so they are tested in milliseconds with no DOM, and the component only shows what they return. They also copy the server's validator on purpose: the server is the real judge (the client can be bypassed), the client copy only avoids a round trip for a request that would be refused anyway. The risk is drift between the two, so both have tests for the same cases.

**ملاحظة:** القواعد في ملف عادي بدون React يسهّل اختبارها، ونسختها في الواجهة للراحة بس؛ السيرفر هو الحكم الحقيقي.

## Q170. How do you draw a waveform and a draggable selection in the browser?

**Answer:**
The page downloads the file as a blob (the token cannot go in an `<audio>` tag), and wavesurfer.js decodes it with the Web Audio API and draws peaks on a canvas. Its Regions plugin gives a draggable, resizable region; its `region-updated` event is turned into the trim numbers, and when the numbers are typed the region is moved to match, with a small tolerance so the two updates do not loop. Decoding a big file is heavy, so above 50 MB the page skips it and keeps the number fields. In tests the component is replaced by a stand-in, because jsdom has no canvas or audio decoding.

**ملاحظة:** الموجة بتتفك في المتصفح، فالملفات الكبيرة بنتجنبها، والأرقام دايمًا بديل شغّال.

## Q171. Why add a `/source` endpoint instead of reusing `/download`?

**Answer:**
`/download` is defined as "the finished result of a DONE clip". Before the first edit there is no result, only the upload, so the edit screen would have nothing to show. Bending `/download` to also serve sources would blur a rule other code and tests rely on. A separate endpoint has its own rule (owner only, state UPLOADED only), reuses the same range-streaming code, and has its own tests (other user gets 404, wrong state gets 409, one range works, every storage stream is closed). The cost is one more read path to watch for egress and abuse.

**ملاحظة:** endpoint جديد بقاعدة واضحة أحسن من تغيير معنى endpoint قديم له اختبارات.

## Q172. What does "a new result resets the tools" mean in React, and how is it done?

**Answer:**
The tools hold numbers that were right for one piece of audio (an end time of 6 seconds on a 16 second clip). After an edit the clip is shorter, so the same numbers would be wrong. Giving the editor component a `key` made of the clip id, its state and `doneAt` makes React throw the old instance away and build a new one with fresh state when the result changes. It is simpler and less error-prone than an effect that tries to reset each field.

**ملاحظة:** تغيير الـ key بيخلّي React يبدأ المكوّن من جديد، وده أبسط من تصفير كل حقل بإيدينا.

## Q173. Why does a wrong password on "change password" or "delete account" count toward the login lock?

**Answer:**
Because these endpoints are a second place to guess the same password. They are reachable with an access token, and a stolen token (valid 15 minutes) would let an attacker try guesses there without ever touching the login endpoint and its lock. Sharing one counter closes that door. The count must be saved even though the request then fails with an error: if the failing code ran inside a transaction that rolls back on the exception, the counter would roll back too, so the count is written in its own short transaction (or outside any transaction) before the exception is thrown.

**ملاحظة:** نفس العدّاد لكل الأماكن اللي ممكن تتخمّن فيها كلمة المرور، ولازم يتسجّل خارج الـ transaction اللي بيتلغي عند الخطأ.

## Q174. After "sign out everywhere" can a stolen phone still use the account?

**Answer:**
For a short time, yes. Revoking the refresh tokens stops the phone from getting new access tokens, but an access token that was already issued is a signed JWT that the server verifies without a lookup, so it works until it expires (15 minutes here). Closing that gap needs state per request (a token version on the user row, checked on every call), which costs a database read each time. For a small private tool the 15-minute window is accepted and the screen says so, instead of promising an instant logout it cannot give.

**ملاحظة:** الـ refresh token بيتلغي فورًا، لكن الـ JWT اللي اتصدر قبل كده بيفضل شغّال لحد ما ينتهي، فكتبنا ده في الصفحة.

## Q175. Why can a focused input inside a dialog lose focus after every key, and how do you fix it?

**Answer:**
The dialog moved focus to its safe button in an effect that depended on the `onCancel` callback. The parent passed a new function on every render, and typing in the input re-rendered the parent, so the effect ran again and stole the focus after each character. The fix is to focus once on mount and keep the newest callback in a ref that the keydown handler reads, so the effect has no changing dependency. A test that types a whole password into the field and checks what was sent caught it: only the first character arrived.

**ملاحظة:** أي callback بيتغيّر مع كل render ممكن يعيد تشغيل effect؛ نحطه في ref لو مش عايزينه يعيد التشغيل.

## Q176. Why is a ban stored in its own table instead of a flag on the user row?

**Answer:**
Because deleting the account deletes the row, and a flag would disappear with it, so the same person could register again with the same address. A separate table keyed by the lower-cased e-mail survives the deletion and is checked at every door (password sign-up, Google login, the end of the Google sign-up). The existing account, if any, is also closed with a BANNED status so that it cannot sign in while it still exists, and its refresh tokens are revoked so open sessions end. The limit: a ban matches the address string, so variants such as Gmail dots or plus tags get past it; we recorded that instead of pretending the ban is absolute.

**ملاحظة:** الحظر في جدول منفصل عشان يفضل بعد حذف الحساب، والحدّ إنه بيطابق الإيميل نفسه.

## Q177. How does a timed suspension end without a scheduled job?

**Answer:**
The row stores `suspended_until`. At every sign-in a small component checks whether the date has passed and, if so, writes the account back to ACTIVE before deciding, so the suspension ends exactly on time. A background job only tidies the rows so the admin list stays true, and the list itself computes the effective status from the date. A job alone would have an error window equal to its interval (here 6 hours) and would depend on the app being awake, which the free host is not always. The important detail is that suspending also revokes every refresh token, otherwise the old sessions would come back to life when the date passes.

**ملاحظة:** الإيقاف بينتهي وقت أول تسجيل دخول، والـ job بس بتنضّف. ولازم نلغي الـ refresh tokens وقت الإيقاف.

## Q178. Why does the admin send a reset link instead of choosing the person's password?

**Answer:**
An administrator who knows a user's password can act as that user, and the user cannot prove later that it was not the admin. A reset link keeps the secret with its owner: the admin only triggers the mail, the person picks the password, and every action leaves an audit line. It also fixes the real problem (the person cannot get in) without sending a password through a chat app. The cooldown on the mail stops a double click from flooding an inbox.

**ملاحظة:** الأدمن بيبعت لينك بس، والشخص هو اللي بيختار كلمته، وده بيحمي الاتنين.

## Q179. How do you let an admin see usage without breaking the dependency rules or the privacy promise?

**Answer:**
The identity code must not know about clips, which an architecture test enforces. So the `user` package defines a small interface, `AccountUsageReader`, that returns only a count and a byte total per user, and the clip package implements it with one grouped query for the whole page. The admin therefore sees how much each person stores but never a title, a file or an audio stream, and the dependency arrow still points from the feature to the shared package, not the other way.

**ملاحظة:** نفس فكرة الـ eraser: الواجهة في `user` والتنفيذ في `clip`، والأدمن بيشوف أعداد بس.

## Q180. A confirmation link is opened on a phone, but the sign-up page waits on the laptop. How do you move the laptop on, without leaking which e-mails have accounts?

**Answer:**
Two cases. In the same browser, another tab can tell the waiting tab through a `BroadcastChannel`: no server call, so nothing leaks. On another device the page can only find out by asking the server, and a plain "is this e-mail confirmed?" endpoint is an account-enumeration hole, because anyone could ask about any address. The safe design gives the browser a secret, random ticket when it registers and the page polls with that ticket; only the registering browser can ask. For a small private tool I did the cheap part (clear "I confirmed it, sign in" button, a hint for the other-device case, same-browser signal) and recorded the ticket as a known limitation.

**ملاحظة:** المشكلة ظهرت في أول تجربة حقيقية على الإنتاج، وهو بالظبط سبب التجربة اليدوية: السلوك الحقيقي بيكشف مشاكل ما بتظهرش في الاختبارات. قرار التأجيل اتسجّل في الـ ledger (L128).

## Q181. Why did publishing the Google sign-in app need a privacy policy page, and how did you write one that is true?

**Answer:**
Google will not publish an OAuth app (move it out of "Testing", where only listed test users can sign in) without a public privacy policy link, and the law expects one anyway for a site that collects e-mail addresses. I wrote it from the code, not from a template: what is stored (e-mail, password hash, Google id, files, consent, security records), what is not (no analytics, no ads, admin sees only counts), how long (until deletion; automatic deletion is only planned, and the text says "planned", not "30 days"), and who processes data (hosting, database, storage, mail). Each sentence can be checked against the schema or the code. The text carries a version that the backend stores when someone accepts it, so a later change can be told apart from what a user agreed to. It is a draft, not legal advice, and an open limitation says so.

**ملاحظة:** أهم نقطة: ما نكتبش في الخصوصية وعد مش موجود في الكود (زي "نحذف بعد 30 يوم") عشان الصفحة تفضل صادقة. ورقم الإصدار في النص لازم يطابق اللي بيتسجل وقت الموافقة.

## Q182. How did you add five new audio effects without letting users send commands to FFmpeg?

**Answer:**
The list of operations is a sealed interface, and the JSON `type` picks one of its records (PITCH, REVERSE, LOOP, EQ, ECHO). A user never sends text, only numbers, and each number is checked against a range before anything is queued (pitch -12 to 12 semitones and not zero, loop 2 to 10, ten equaliser gains of -12 to +12 dB, echo delay and decay). The filter text is then built by our own code with the numbers formatted without a locale, so a comma or a string cannot reach FFmpeg. The order of the filters is fixed (speed, pitch, reverse, loop, eq, echo, fade, volume, normalize), so the same request always gives the same result and fade positions can be computed from the final length.

Real FFmpeg tests found two things a unit test would have missed: the echo adds one delay of tail to the length (the length check would have failed for long delays), and ten equaliser bands one octave wide add up, so -12 dB on every band became -17 dB; a width of 0.7 octave fixed it.

**ملاحظة:** الدرس إن اختبار FFmpeg الحقيقي بيكشف حاجات الاختبار النظري مش هيشوفها: طول الصدى، وتراكم نطاقات الإيكولايزر.

## Q183. How do you merge clips safely: ownership, concurrency, and not destroying the inputs?

**Answer:**
A merge is a new clip with its own row and file; the inputs are never touched, and a small table (`clip_sources`) only remembers which clips it came from and in what order. Every input id is loaded with the owner-checked lookup, in one place, so someone else's clip or a missing one gives the same 404 and nothing is revealed (an IDOR guard, enforced by an ArchUnit rule that lists the only classes allowed to read clips by id). The new clip is created QUEUED with its space reserved under the same user-row lock as an upload, so two merges at once cannot both pass the quota check.

Concurrency: while the merge job is queued or running, its inputs cannot be deleted or edited again (a query on `clip_sources` joined to the derived clip's state), and the merge bumps each input's JPA version (`OPTIMISTIC_FORCE_INCREMENT`), so a delete in the same instant fails its own save instead of removing a file the job is about to read. The job handler has a separate branch for merges and never deletes an input's file (the single-clip path deletes its source, which is the opposite). The crossfade is FFmpeg's `acrossfade` chained once per join, and the expected length (sum minus one overlap per join) is checked against what ffprobe says.

**ملاحظة:** أخطر نقطة كانت إن مسار المعالجة العادي بيمسح الملف المصدر بعد النجاح، فلازم مسار الدمج ما يمسحش ملفات المدخلات أبدًا. واختبار FFmpeg حقيقي بيتأكد إنها لسه موجودة في التخزين.

## Q184. Why can FFmpeg's `amix` make a mix quieter than you expect, and how do you fix it?

**Answer:**
By default `amix` divides every input by the number of inputs so the sum cannot clip. Mix three clips and each one plays at a third, so a slider that says 100% would not mean 100%. We turn that off (`normalize=0`) so the gain of each input is exactly what the user set, and then we protect against the clipping ourselves: the sum can pass full scale (digital clipping, a harsh crackle), so a limiter (`alimiter`) at the end holds the peaks under 0.95. Each input is first scaled with `volume` and shifted with `adelay` for its start time, and the result lasts until the latest end (`duration=longest`). The trade-off is that the limiter slightly changes the loudness of very loud mixes, so a browser preview without the same limiter will not match the server result exactly.

**ملاحظة:** الـmute والـsolo مش محتاجين كود على السيرفر: الـmute يعني gain = 0 والـsolo يعني الباقي gain = 0. والاختبار بيقيس بـFFmpeg حقيقي إن 25% بيقلل حوالي 12 ديسيبل، وإن البداية المتأخرة بتسيب صمت قبلها.

## Q185. How do you ship a small library of static assets (sounds) with an application, and why did you sync it at start-up?

**Answer:**
The files are version-controlled with their licences (CC0 packs plus the licence text), converted by a script into the exact format the system uses (standard MP3, peak-normalised so gain 100% means a similar loudness for every sound) and placed in the jar. At start-up an idempotent job upserts a catalog row per sound (keyed by a unique slug) and uploads the file to object storage only if it is missing. Failures are caught per sound and only hide that sound, so a storage outage cannot stop the application from starting. I chose this over an admin import command because production would then need a manual step with secrets, and over serving from the classpath because the mix job already reads inputs from storage. The data model keeps the source of a derived clip as "a clip or a sound" with a CHECK constraint (`num_nonnulls(...) = 1`), so the database itself refuses a row with both or neither. Sounds are never deleted, only hidden, because finished clips made with them are independent files.

**ملاحظة:** الأهم قانونيًا إن كل صوت له رخصة مسجلة (CC0 من Kenney) في `docs/licences.md` وفي الجدول نفسه. والمزامنة عند التشغيل بتغني عن أمر أدمن يدوي على الإنتاج.

## Q186. Why does the screen check the rules of a merge when the server checks them again?

**Answer:**
They answer different questions. The server's checks are the security and consistency boundary: it cannot trust any client, and some rules (ownership, quota under a lock, a clip being changed at that moment) can only be decided there. The screen's checks are for the person: the same simple rules (2 to 10 places, a clip at least twice the overlap, at most 20 minutes, room for one more clip) are calculated in one small pure module (`mergeModel.ts`) that is unit-tested, so the button explains and stays disabled instead of sending a request that is sure to fail. The two must never disagree silently, so the server's message is always shown when it refuses, and the list is refetched because the reason is often that something changed (a clip was deleted in another tab). Selection state is kept by clip id in the order of ticking and filtered against the latest list on every render, so a refresh by polling can never leave a tick on a clip that is gone. Repeating a clip is a row with its own key, not a second selection of the same id.

**ملاحظة:** الواجهة بتحسب نفس القواعد عشان تشرح للمستخدم قبل الإرسال، لكن السيرفر هو الحكم الأخير. والـrename بيتمنع على مقطع شغّال لأن الـjob بيكتب الصف وهو بيخلص، فالاسم الجديد ممكن يضيع.

## Q187. How do you build an audio preview in the browser, and what do you do about memory and testing?

**Answer:**
The Web Audio API turns each clip into an AudioBuffer (decoded, uncompressed samples), and for each row of the mix a buffer source goes through its own gain node into a shared output; a start time is just the moment passed to `source.start()`, and the playhead is read from the audio context's own clock (`currentTime`), never from timers, so it cannot drift from what is heard. Two real problems: memory and testing. Decoded audio is huge (a stereo minute at 44.1 kHz is about 21 MB), so the context runs at 22.05 kHz (the browser resamples while decoding), each different file is decoded once and cached, and above a total length the preview is switched off while the server-side mix still works. For tests, everything that touches the hardware sits in one small module behind an interface; the rules (what is audible with mute and solo, the length of the result, the request that is sent, the peaks for the drawing) are pure functions with unit tests, the screen is tested with a fake player, and the actual sound is left to a manual test that is written down. The preview is honest about being an approximation (a soft compressor instead of the server's limiter), and the screen says so.

**ملاحظة:** الصف المكتوم مش بيتبعت للسيرفر، فاللي تسمعه هو اللي بيطلع. والمسافة الزمنية بتفضل شمال لليمين حتى في العربي لأن الزمن مش بيتعكس.

## Q188. How do you build a draggable timeline without the thing under the pointer jumping, and keep it accessible?

**Answer:**
Keep one source of truth (the start time in milliseconds) and let every control, the drag, the number field and the nudge buttons, only change that value; the picture is derived from it, so they can never disagree. For the drag, use pointer events with pointer capture (so the move events keep coming even when the pointer leaves the element, and one code path serves mouse, pen and touch), set `touch-action: none` so the browser does not scroll instead, and compute the new value from the distance moved since the start of the drag, not from absolute positions, then snap it. The conversion from pixels to time uses the lane's width and the timeline length as they were when the drag began; if the timeline were allowed to grow while you hold a block, the scale would change under your hand and the block would jump. The maths is a pure function, so it is unit tested without a browser (jsdom cannot really drag). For accessibility a draggable thing must also work without a mouse: give it `role="slider"` with value and text, and handle arrow keys.

**ملاحظة:** الرقم في الصف والبطاقة على الخط الزمني والزرين كلهم بيغيّروا نفس القيمة، فمستحيل يختلفوا.

## Q189. When the UI offers a free choice but the backend has a fixed rule, what do you do?

**Answer:**
Do not let the screen promise something the server will not do. Our edit tools are applied by the server in one fixed order (trim, speed, fade, volume, normalize) because that order gives sound that is always valid, for example cutting first so nothing is processed that is thrown away, and normalizing last so the final level is right. An early design let the person rearrange the chips, which would have shown one order and produced another. The options were to change the backend (a risky change touching every test and the stability of results) or to make the UI tell the truth: the chain is shown in the real order and a line says it is fixed. We chose the second, and recorded it. The general rule is that the UI should be a faithful picture of what the server will do; if a feature needs the two to differ, change the contract on purpose and test it, not by accident. The chips are also derived from one state object (which tools are enabled), so the chain, the request and the validation can never disagree.

**ملاحظة:** الشرائح بتتعرض بالترتيب الحقيقي اللي السيرفر بيطبقه، وسطر بيقول إن الترتيب ثابت، فالشاشة ما تكدبش على المستخدم.

## Q190. How do you turn technical parameters into controls a normal person understands?

**Answer:**
Keep the API exact and make the screen friendly on top of it. The server's equaliser takes ten gains in decibels; the screen shows three sliders (low, middle, high), each setting a few bands together, with the ten behind a button for those who want them, and the slider shows the average when the bands differ. The echo takes a delay in milliseconds and a decay; the screen offers "light", "room" and "big hall" that fill in those two numbers, which stay visible and adjustable. The presets are only client-side shortcuts, so the server contract does not change and nothing new needs validating there. The same rules the server enforces (a pitch of zero is not an operation, a flat equaliser is nothing, reverse and loop are limited in length) are copied into small pure functions so the person sees the problem before sending, while the server remains the real judge.

**ملاحظة:** الأزرار الجاهزة بتملى نفس الأرقام اللي السيرفر فاهمها، فمفيش تغيير في الباك إند.

## Q191. How do you preview a server-side audio edit in the browser without lying to the user?

**Answer:**
Reproduce the server's pipeline as pure functions over the samples, in the same order and with the same numbers (the same echo formula, the same filter width, linear fades), and test them on tiny inputs: an impulse shows the echo, a ramp shows cut, reverse and loop, a later window must equal the same part of the whole. Only the piece that will be played is computed, starting a little earlier so that echo and filters are already running. What the browser cannot imitate (pitch shifting, loudness normalization) is not faked and not silently skipped: the preview is switched off and names the tool. A preview made before the last change is thrown away, and a line says it is close, not identical, because the real judge is the server. One honest cost: the browser must decode the whole file to cut a piece out of it, so the preview has a length cap.

**ملاحظة:** المعاينة الناقصة أسوأ من مفيش معاينة، عشان كده لو فيه أداة مش بتتقلّد الأزرار بتتقفل ويتكتب السبب.

## Q192. How do you add a new audio effect without opening a hole for command injection or breaking old behaviour?

**Answer:**
The request never carries filter text. Each effect is a record in a sealed `Operation` interface with a closed JSON type, and here its only parameter is an enum (light, medium, strong), so the worst a client can send is an unknown value, which is a 400. The server alone turns the choice into an FFmpeg filter string, and inserts it at a fixed place in the chain: the noise gate before the equaliser and compressor, because they would raise the very hiss the gate should remove. Before choosing the numbers I measured the filters on test tones: the chorus lowered the level by a few decibels and added a tail of some tens of milliseconds, so the builder raises the level back and trims the tail, which keeps the length calculation (used for quota, fades and limits) true. Tests check the filter text and the order without FFmpeg, and the effect itself with FFmpeg by measuring loudness and duration. Old tests that used "CHORUS" as their example of an unknown type, and assumed a limit of 10 operations, had to be updated, which is a sign they were testing the right things.

**ملاحظة:** المستخدم بيختار قوة من 3 بس، والسيرفر هو اللي بيكتب أمر FFmpeg، وفي مكان ثابت في الترتيب.

## Q193. How did you choose a noise reduction method, and how do you ship a model file with a Spring Boot application?

**Answer:**
I did not choose by reading about filters; I built a test with a known answer. The author recorded a clean voice, I mixed it with a wind recording, ran several candidates on the mix, and measured the level in the places where the clean recording is silent. The classic filters (a high-pass and FFT denoising) did nothing against wind that changes all the time, while small recurrent network models (FFmpeg's `arnndn`) lowered it by 10 to 15 dB. The numbers only cover the pauses, so the author made the final choice by ear. Two engineering details followed. The model output is 10 ms late, so the chain pads the end and cuts the start to keep the length. And FFmpeg needs the model as a real file, while inside a jar it is only an entry, so the engine copies the classpath resource into the job's temporary working directory and names it with a relative path, which also avoids escaping a Windows drive colon in the filter text.

**ملاحظة:** جرّبنا على صوت نضيف مدموج مع هوا، فنعرف "الإجابة الصح" ونقيس عليها، والقرار الأخير كان بالودن.

## Q194. How do you delete user data automatically without ever deleting it by surprise?

**Answer:**
Make deletion depend on evidence, not only on a date. A finished clip has `expires_at`, and two columns that record that each reminder was really accepted by the mail provider. The purge needs the date to be past and the second reminder to be recorded, and if that reminder goes out late, the date is moved so the person still gets the promised two days. So a broken mail provider keeps files instead of losing them. Every query means "everything that is due", never "since the last run", so a host that slept does the same work late. The claim is one guarded UPDATE: it only matches if the clip is still DONE, still overdue and not an input of a waiting merge or mix, so an edit started a moment earlier wins. Then files are removed, then the row; if a step fails the orphan sweep finishes it. A new result clears the reminder columns, because it starts a new 30 days.

**ملاحظة:** القاعدة: من غير تذكير اتبعت فعلًا مفيش مسح، والفشل دايمًا في اتجاه إن الملف يفضل.

## Q195. A user uploaded a file and could not use it. What was wrong and how did you fix it?

**Answer:**
Two states looked like one to the person. An upload only stored the file (`UPLOADED`); merge and mix need a finished result (`DONE`), which only an edit produced, and the screen did not say so. Better error text would have explained the rule, but the rule itself served nobody, so we removed the gap: the upload now publishes a `ClipUploaded` event inside its own transaction and the editing side queues a conversion job with no operations. It is the same queue, the same retries and the same completion code as an edit, so no new path to maintain. The event keeps the dependency direction (the clip package does not know the editing package). Because the listener runs inside the transaction, a clip can never be stored without its job. The costs are honest ones: every upload now uses the worker, and the privacy notice had to change, since an untouched upload no longer disappears after 24 hours.

**ملاحظة:** لما قاعدة صحيحة تقنيًا تلخبط المستخدم، ساعات الحل إنك تشيل الخطوة، مش تشرحها.

## Q196. Your API runs on a small host, but one feature needs a heavy model. How did you connect them?

**Answer:**
The model runs as a separate function on a serverless host that costs money only while it works. The first design had the worker pull jobs from our API, which suits an always-on machine; here polling would have kept a paid container awake, so the direction is reversed: the API starts a job and later asks for its state, which also means the API needs no new inbound endpoint. The worker is given presigned URLs for one job, never storage or database credentials, so a problem there cannot read other people's files. Because a request can now spend money, the limits are part of the design: song length checked on both sides, one retry only, a cap on containers and a per-person daily limit.

**ملاحظة:** الفكرة الأساسية: مين بينده على مين، والعامل ما معهوش مفاتيح، وكل طلب له تكلفة فلازم حدود.

## Q197. Your unit tests passed, yet the worker failed in the cloud. Why, and what did you change?

**Answer:**
The tests replaced the model with a fake so they stay fast and need no downloads. That also hid what only the real image can show: the audio library had no backend to write WAV files, because the earlier experiment had saved MP3 with another library. One short run of the real models inside the real image found it, and one dependency fixed it. The lesson is to keep the fast tests and add a small smoke run of the real artefact before trusting it, the same reason the Java pipeline builds the Docker image and runs ffmpeg inside it.

**ملاحظة:** الاختبار بالـfake بيتأكد من المنطق بس، مش من إن البيئة الحقيقية كاملة.

## Q198. A feature waits several minutes for another machine. How did you model it without blocking anything?

**Answer:**
I did not reuse the edit queue, whose single worker thread would have waited for minutes and held every other edit. A separation is a row with a state (queued, running, done, failed) and a short scheduled step that either sends it or asks about it, so no thread and no transaction waits. State changes are guarded updates, one active job per person is a partial unique index, and the daily limit is counted under the same user row lock as an upload. The poller reads the database only while something is in progress, because a database that scales to zero would otherwise never sleep.

**ملاحظة:** الصف في قاعدة البيانات هو اللي "بيستنى"، مش الـthread.

## Q199. How can another service read and write your files without your storage keys?

**Answer:**
With presigned URLs: the API signs a URL that allows one operation on one object for a limited time, and sends it with the job. The worker gets one URL to download the song and one per result to upload, and nothing else. A test against a real MinIO proves that a client with no credentials can use them, and the URLs are treated as secrets: never logged, never put in an error message.

**ملاحظة:** لينك مؤقت = صلاحية صغيرة لملف واحد ووقت محدد.

## Q200. The user wants to mute one instrument and hear the change at once. How did you build that?

**Answer:**
The server returns each part as its own file. The browser decodes them all, starts them on the same Web Audio clock so they stay in step, and puts a gain node on each one. Mute and solo only change a gain value, so the change is heard immediately and nothing is sent to the server or restarted. The audio hardware sits behind a small interface, so the screen is tested with a fake player because the test environment has no Web Audio. The cost is memory, since every part is held decoded, which is one reason the length is limited to five minutes.

**ملاحظة:** الكتم مجرد تغيير رقم الصوت لمسار واحد، مش ملف جديد.

## Q201. In production every call to your worker got 401. How did you find the cause?

**Answer:**
I narrowed it one step at a time. The application log gave the class of the failure, Unauthorized, so the address and the network were fine. The same values looked correct on the host, so I made the same request from a laptop without the application: still refused, which cleared our code and the host's settings. Then I asked the provider which tokens existed and which environments they were allowed in: the token existed but was allowed in none, because the workspace uses role based access. Allowing it fixed everything. A secret that had been shown in a screenshot on the way was deleted and replaced.

**ملاحظة:** اعزل المشكلة: الكود، ولا الإعدادات، ولا الصلاحيات عند الطرف التاني.

## Q202. How did you give one account different limits without a second limits system?

**Answer:**
The users table already had nullable override columns, and one service answered "what may this account use?": its own number when set, else the default from the settings table. So the work was a small admin endpoint and a form, plus one more column for the daily separations, which cost money. NULL means "follow the default", so changing the default still reaches everyone who was not singled out, and zero means switched off. Lowering a limit deletes nothing; it only stops new things. The admin may set their own, unlike the destructive actions, and each change is written to the audit log.

**ملاحظة:** NULL = "زي الباقي"، مش صفر. الفرق ده مهم.

## Q203. A call to an outside service takes minutes and allows only a few requests a minute. How did you build it?

**Answer:**
The request only checks the limits, writes a row and returns 202. One background thread takes the row after the transaction commits, cuts a long text at sentence ends, and calls the service piece by piece with a pause between calls. When the first model reports its quota is used up, it switches to the second. No database transaction is open during the calls. After a restart the unfinished rows are picked up again, and an attempt number makes sure only the newest run can save the result. The browser asks for the state every few seconds.

**ملاحظة:** الفكرة: الطلب يرجع بسرعة، والشغل الطويل في الخلفية، وحالته متسجلة في قاعدة البيانات.

## Q204. How do you use a language model's answer safely in your program?

**Answer:**
I ask for JSON that follows a schema, and I still check everything: the number of notes, the range of each note, the total length. I also shaped the question so that a wrong answer is hard: the model does not send pitches, it sends degrees of the chosen scale, so it cannot leave the scale. What the user chose is never taken from the model. If the answer is unusable, the next model is tried, and the lyrics are passed as data with an instruction not to follow anything written in them.

**ملاحظة:** رد الموديل = مدخل من برّه: لازم يتفحص زي أي مدخل من المستخدم.

## Q205. How do you make sure data copied from a deleted record does not stay behind?

**Answer:**
I keep the words of the lyrics in the melody row, and they must go when the audio clip goes. The foreign key to the clip is `ON DELETE SET NULL`, which clears only the id. So a trigger empties the words whenever the id becomes null. It works however the clip is deleted: by the user, by the clean-up job or by deleting the account. A soft-deleted clip is handled in the query, which returns the words only while the clip is done.

**ملاحظة:** الـ `ON DELETE SET NULL` بيمسح المفتاح بس، مش البيانات المرتبطة بيه. الـ trigger بيقفل الثغرة دي مهما كانت طريقة المسح.

## Q206. How do you remove a feature whose database migration already ran in production?

**Answer:**
I do not delete or edit the old migration files: Flyway compares them with its history table and would refuse to start. I delete the code and add a new migration that drops the table and the column. During a rolling deploy the old version may still be running for a moment, so for an important table I would first release code that stops using it and drop it in a later release.

**ملاحظة:** الـ migrations تاريخ: بنضيف عليه ومبنمسحوش.

*(The melody feature that Q204 and Q205 come from has been removed.)*

## Q207. When is a GPU worth it for a background job?

**Answer:**
I measured instead of guessing: the same code and model on 8 CPU cores and on a T4 GPU. The GPU was about three times faster, and although one second of it costs more, the job is so much shorter that it was also cheaper per song. It does not remove everything: starting the container and moving the files take the same time, so the user feels less than three times. I tested a whole job on the GPU before deploying and kept the way back written down.

**ملاحظة:** التكلفة = سعر الثانية × عدد الثواني، فالأغلى في الثانية ممكن يطلع أرخص في المجموع.

## Q208. How do you add motion to a page without hurting it?

**Answer:**
I animate only `transform` and `opacity` where I can, because the browser can do them without laying the page out again. The demo on the home page is pure CSS, so it needs no video or images. Every animation stops when the person asks their system for reduced motion, and the drawing is described for screen readers with one label.

**ملاحظة:** الحركة زينة، فلازم الصفحة تفضل مفهومة ومريحة من غيرها.

