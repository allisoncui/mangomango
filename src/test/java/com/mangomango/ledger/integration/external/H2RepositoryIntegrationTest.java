// Generated using Claude Code.

package com.mangomango.ledger.integration.external;

/**
 * External integration with the database: runs every {@link RepositoryContractTest} case against
 * an embedded H2 database, the engine the unit, API and internal integration tests use. If a case
 * passes here and fails on PostgreSQL, those other tests are not telling the truth about
 * production.
 */
class H2RepositoryIntegrationTest extends RepositoryContractTest {}
