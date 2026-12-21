package ru.mirea.dissertation.checks;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.simple.JdbcClient;
import ru.mirea.dissertation.bootstrap.DissertationConclusionsApplication;
import ru.mirea.dissertation.checks.application.api.CheckRegistry;
import ru.mirea.dissertation.templates.application.api.TemplateCatalog;

@SpringBootTest(classes=DissertationConclusionsApplication.class,webEnvironment=SpringBootTest.WebEnvironment.NONE,properties={"spring.datasource.url=${TEST_DB_URL}","pipeline.worker.enabled=false"})
@ActiveProfiles("postgres")
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches=".+")
@Transactional
class SharedCatalogsPostgresTest {
    @Autowired CheckRegistry registry;@Autowired TemplateCatalog templates;@Autowired JdbcClient jdbc;
    @Test void migrationStoresRegistryAndParentReferencesWithoutChangingPreviousEditions()throws Exception{
        var c=SharedCatalogsTest.publish(SharedCatalogsTest.code(),0,List.of(SharedCatalogsTest.required()));var v=registry.publish(c);assertThat(registry.find(v.id())).isEqualTo(v);
        registry.publish(SharedCatalogsTest.publish(v.code(),1,List.of()));assertThat(registry.find(v.id())).isEqualTo(v);
        assertThat(jdbc.sql("SELECT version FROM check_registry_series WHERE code=:code").param("code",v.code()).query(Integer.class).single()).isEqualTo(2);
        var root=templates.publish(SharedCatalogsTest.definition(SharedCatalogsTest.code(),0,"NORMATIVE",null,null),"test.docx",SharedCatalogsTest.docx("{{fact.identity.applicant}}"));var child=templates.publish(SharedCatalogsTest.definition(SharedCatalogsTest.code(),0,"UNIVERSITY",root.id(),null),null,null);
        assertThat(templates.chain(child.id())).containsExactly(root,child);assertThat(templates.original(child.id())).isEqualTo(templates.original(root.id()));
        assertThat(jdbc.sql("SELECT version FROM template_series WHERE code=:code").param("code",child.code()).query(Integer.class).single()).isOne();
    }
}
