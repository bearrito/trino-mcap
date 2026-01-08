package io.trino.plugin.mcap;

import io.trino.testing.QueryRunner;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import static io.trino.testing.TestingSession.testSessionBuilder;
import static org.assertj.core.api.Assertions.assertThat;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TestMcapTableFunction
{
    private QueryRunner queryRunner;

    // Constructor sets up the test environment
    public TestMcapTableFunction()
            throws Exception
    {
        this.queryRunner = createQueryRunner();
    }

    private static QueryRunner createQueryRunner()
            throws Exception
    {
        // For now, return null - we'll implement this if the basic structure works
        // The real implementation would use DistributedQueryRunner
        return null;
    }

    @AfterAll
    void tearDown()
    {
        if (queryRunner != null) {
            queryRunner.close();
            queryRunner = null;
        }
    }

    @Test
    void testFunctionExists()
    {
        // Basic test to verify compilation
        McapMetadataFunction function = new McapMetadataFunction(new LocalFileAccessor());
        assertThat(function).isNotNull();
        assertThat(function.getFileAccessor()).isNotNull();
    }
}
