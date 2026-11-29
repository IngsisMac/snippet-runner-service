package ingsis.snippet.runner.controller

import com.fasterxml.jackson.databind.ObjectMapper
import ingsis.snippet.runner.config.SecurityConfig
import ingsis.snippet.runner.controller.dto.ExecutionInputRequest
import ingsis.snippet.runner.controller.dto.StartExecutionRequest
import ingsis.snippet.runner.execution.ExecutionProperties
import ingsis.snippet.runner.execution.ExecutionSession
import ingsis.snippet.runner.execution.ExecutionSessionRegistry
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest
import org.springframework.boot.test.mock.mockito.MockBean
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.util.UUID

@WebMvcTest(InternalExecutionController::class)
@Import(SecurityConfig::class)
class InternalExecutionControllerTest {
    @Autowired
    private lateinit var mockMvc: MockMvc

    @Autowired
    private lateinit var objectMapper: ObjectMapper

    @MockBean
    private lateinit var registry: ExecutionSessionRegistry

    private lateinit var executionId: UUID

    @BeforeEach
    fun setUp() {
        executionId = UUID.randomUUID()
    }

    @Test
    fun shouldStartExecutionAndReturnId() {
        val session = ExecutionSession(executionId, "println(\"hi\");", "1.1", emptyMap(), ExecutionProperties())
        whenever(registry.start(eq("println(\"hi\");"), eq("1.1"), any())).thenReturn(session)

        mockMvc
            .perform(
                post("/runner/executions")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(StartExecutionRequest("println(\"hi\");", "1.1"))),
            ).andExpect(status().isCreated)
            .andExpect(jsonPath("$.executionId").value(executionId.toString()))
    }

    @Test
    fun shouldReturnExecutionStatus() {
        val session = ExecutionSession(executionId, "println(1);", "1.1", emptyMap(), ExecutionProperties())
        whenever(registry.get(executionId)).thenReturn(session)

        mockMvc
            .perform(
                get("/runner/executions/$executionId")
                    .with(jwt()),
            ).andExpect(status().isOk)
            .andExpect(jsonPath("$.executionId").value(executionId.toString()))
            .andExpect(jsonPath("$.done").value(false))
    }

    @Test
    fun shouldStreamExecutionEventsOverSse() {
        val session = ExecutionSession(executionId, "println(\"ok\");", "1.1", emptyMap(), ExecutionProperties())
        session.run()
        whenever(registry.get(executionId)).thenReturn(session)

        val mvcResult =
            mockMvc
                .perform(
                    get("/runner/executions/$executionId/stream")
                        .with(jwt()),
                ).andExpect(request().asyncStarted())
                .andReturn()

        mockMvc
            .perform(asyncDispatch(mvcResult))
            .andExpect(status().isOk)
    }

    @Test
    fun shouldSubmitInputToExecution() {
        val session =
            ExecutionSession(executionId, "let x: string = readInput(\"?\");", "1.1", emptyMap(), ExecutionProperties())
        whenever(registry.get(executionId)).thenReturn(session)

        mockMvc
            .perform(
                post("/runner/executions/$executionId/input")
                    .with(jwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(ExecutionInputRequest("hello"))),
            ).andExpect(status().isAccepted)
    }

    @Test
    fun shouldCancelExecution() {
        mockMvc
            .perform(
                delete("/runner/executions/$executionId")
                    .with(jwt()),
            ).andExpect(status().isNoContent)

        verify(registry).cancel(executionId, "Execution cancelled by the user")
    }
}
