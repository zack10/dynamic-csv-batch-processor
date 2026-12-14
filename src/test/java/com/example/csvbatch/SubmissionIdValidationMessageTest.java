package com.example.csvbatch;

import com.example.csvbatch.batch.SubmissionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
    "app.launch=false",
    "app.work-directory=target/submission-id-validation-work",
    "spring.datasource.url=jdbc:h2:mem:submission-id-validation;DB_CLOSE_DELAY=-1"
})
class SubmissionIdValidationMessageTest {
    @Autowired
    SubmissionService submissions;

    @Test
    void rejectedSubmissionIdExplainsAcceptedFormat() {
        assertThatThrownBy(() -> submissions.submit("../escape", Path.of("examples/team-a.csv"),
            Path.of("examples/team-a.yaml"), "validate-only", false))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessage("Invalid submissionId: use 1 to 80 letters, digits, \"_\" or \"-\", starting with a letter or digit");
    }
}
