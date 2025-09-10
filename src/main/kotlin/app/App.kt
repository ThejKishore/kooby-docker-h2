package app

import com.codahale.metrics.MetricRegistry
import com.codahale.metrics.health.HealthCheckRegistry
import com.codahale.metrics.health.jvm.ThreadDeadlockHealthCheck
import com.codahale.metrics.jvm.FileDescriptorRatioGauge
import com.codahale.metrics.jvm.GarbageCollectorMetricSet
import com.codahale.metrics.jvm.MemoryUsageGaugeSet
import com.codahale.metrics.jvm.ThreadStatesGaugeSet
import com.fasterxml.jackson.databind.ObjectMapper
import io.jooby.*
import io.jooby.hikari.HikariModule
import io.jooby.jackson.JacksonModule
import io.jooby.jdbi.JdbiModule
import io.jooby.jetty.JettyServer
import io.jooby.kt.Kooby
import io.jooby.kt.require
import io.jooby.kt.runApp
import io.jooby.metrics.MetricsModule
import io.jooby.output.OutputOptions
import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.info.Contact
import io.swagger.v3.oas.annotations.info.Info
import io.swagger.v3.oas.annotations.info.License
import io.swagger.v3.oas.annotations.media.ArraySchema
import io.swagger.v3.oas.annotations.media.Content
import io.swagger.v3.oas.annotations.media.Schema
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.tags.Tag
import org.eclipse.jetty.util.thread.QueuedThreadPool
import org.jdbi.v3.core.Jdbi
import java.util.concurrent.Executors

@OpenAPIDefinition(
    info = Info(
        title = "Title",
        description = "description",
        termsOfService = "Terms",
        contact = Contact(
            name = "Jooby",
            url = "https://jooby.io",
            email = "support@jooby.io"
        ),
        license = License(
            name = "Apache",
            url = "https://jooby.io/LICENSE"
        ),
        version = "10",
    ),
    tags = [Tag(name = "mytag")]
)
class App: Kooby({

    log.info(" getting data from environment {} ",environment.config.getString("db.url"))
    val jdbiModule = JdbiModule()

    val metricRegistry = MetricRegistry()
    val healthCheckRegistry = HealthCheckRegistry()

    //initialize modules
    install(OpenAPIModule())
    install(JacksonModule(ObjectMapper()))
    install(HikariModule()
        .metricRegistry(metricRegistry)
        .healthCheckRegistry(healthCheckRegistry)
    )
    install(jdbiModule)
    install(MetricsModule(metricRegistry,healthCheckRegistry,"/actuator")
        .threadDump()
        .ping()
        .healthCheck("deadlock", ThreadDeadlockHealthCheck())
        .healthCheck("deadlock", ThreadDeadlockHealthCheck())
        .metric("memory", MemoryUsageGaugeSet())
        .metric("threads", ThreadStatesGaugeSet())
        .metric("gc", GarbageCollectorMetricSet())
        .metric("fs", FileDescriptorRatioGauge()))

    val jdbi = require(Jdbi::class)

    log.info("got jdbi instance {}",jdbi)


    jdbi.useHandle<Exception> {
        it.execute("CREATE TABLE IF NOT EXISTS users (id INTEGER PRIMARY KEY, name VARCHAR)")
        it.execute("INSERT INTO users (id, name) VALUES (?, ?)", 1, "Pedro")
        it.createUpdate("INSERT INTO users (id, name) VALUES (:id, :name)")
            .bind("id", 2)
            .bind("name", "Jose")
            .execute()
    }



    use {
        val start = System.nanoTime()
        val response = next.apply(ctx)
        val end = System.nanoTime()
        val took = end - start
        log.info(
            " {} \"{} {}\" time took: {} nanoseconds",
            ctx.getRemoteAddress(),
            ctx.getMethod(),
            ctx.getRequestPath(),
            took
        )
        response
    }

    error { ctx, cause, statusCode ->
        val router = ctx.router
        router.log.error("found `{}` error", statusCode.value(),cause)
        ctx.responseCode = statusCode
        ctx.send("found `${statusCode.value()}` error")
    }

    onStarted {
        log.info("--------------------------------------------------")
        log.info("Application '{}' is ready!", getName())
        log.info("Listening http on: http://localhost:{}", getServerOptions().getPort())
        log.info("Listening https on: http://localhost:{}", getServerOptions().getSecurePort())
        log.info("--------------------------------------------------")
    }
    install(OpenAPIModule())


    var routerOptions = RouterOptions().apply {
        ignoreCase(true)
        ignoreTrailingSlash(true)
        isFailOnDuplicateRoutes = true
        normalizeSlash(true)
        resetHeaderOnError(false)
        isTrustProxy = true
        isContextAsService = true
    }


    get("/" ,::greeting)
        .apply { routerOptions.ignoreCase(true).ignoreTrailingSlash(true).normalizeSlash(true)}


    get("/{name}" , ::greetingUser )
        .apply { routerOptions.ignoreCase(true).ignoreTrailingSlash(true).normalizeSlash(true)}

    get("/users" , ::getUsers).attributes.apply {  }
})

fun main(args: Array<String>) {
    System.setProperty("logback.configurationFile", "./conf/logback.xml")
//    System.setProperty("logback.configurationFile", "./conf/logback.xml")
    val threadPool = QueuedThreadPool().apply {
        name = "app-thread-pool"
        reservedThreads = 10
        maxThreads = 100
        virtualThreadsExecutor = Executors.newVirtualThreadPerTaskExecutor()
    }
    val options = ServerOptions().apply {
        output = OutputOptions.defaults()
        compressionLevel = 6
        port = 8080
//        ioThreads = 16
//        workerThreads=200

        compressionLevel = ServerOptions.DEFAULT_COMPRESSION_LEVEL
        defaultHeaders = false
        maxRequestSize = 10485760
        securePort = 8443
        isHttpsOnly =false
        isExpectContinue =true
    }

    runApp( args, JettyServer(options,threadPool) , ExecutionMode.WORKER,  ::App)
}


@Operation(
    summary = "Greet a user whose name is in the URL path.",
    parameters = [
        Parameter(
            name = "name",
            `in` = ParameterIn.PATH,
            required = true,
            description = "User name from path"
        )
    ],
    description = "Greets a user by name from the path"
)
@ApiResponse(description = "This is the default response with user name in the greeting text body")
fun greetingUser(ctx: Context): String {
    val name: String = ctx.path("name").value() // <--- EXPLICIT TYPE
    return "Hello $name!"
}


@ApiResponse(description = "This is the default response text")
fun greeting(ctx : Context) = "Welcome to Jooby!"


@Operation(
    summary = "List all users",
    description = "Returns all users ordered by name"
)
@ApiResponse(
    responseCode = "200",
    description = "Successful operation: returns an array of users",
    content = [
        Content(
            mediaType = "application/json",
            array = ArraySchema(schema = Schema(implementation = User::class))
        )
    ]
)
fun getUsers(ctx: Context){
    val jdbi = ctx.require(Jdbi::class)
    val users: List<User> = jdbi.withHandle<List<User>, Exception> { handle ->
        handle.createQuery("SELECT * FROM users ORDER BY name")
            .map { rs, _ -> User(rs.getInt("id"), rs.getString("name")) }
            .list()
    }
    ctx.render(users)
}

data class User(val id: Int, val name: String)
