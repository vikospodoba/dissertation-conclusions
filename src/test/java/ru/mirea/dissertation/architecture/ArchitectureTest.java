package ru.mirea.dissertation.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ArchitectureTest {
    private static final String ROOT = "ru.mirea.dissertation";
    private static final Set<String> MODULES = Set.of(
            "defense", "documents", "checks", "conclusion", "meeting",
            "pipeline", "templates", "access", "audit", "councilcards"
    );
    private static final Set<String> LAYERS = Set.of(
            "api", "application", "domain", "infrastructure"
    );
    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    @Test
    void domainDependsOnlyOnJavaAndDomainTypes() {
        classes().that().resideInAPackage(ROOT + ".*.domain..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", ROOT + ".*.domain..")
                .check(PRODUCTION);
    }

    @Test
    void applicationDoesNotDependOnTransportOrInfrastructure() {
        noClasses().that().resideInAPackage(ROOT + ".*.application..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + ".*.api..", ROOT + ".*.infrastructure..",
                        ROOT + ".bootstrap..", "org.springframework.web..",
                        "org.springframework.data..", "jakarta.persistence.."
                ).check(PRODUCTION);
    }

    @Test
    void inboundAdaptersUsePublicApplicationContracts() {
        noClasses().that().resideInAPackage(ROOT + ".*.api..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + ".*.domain..", ROOT + ".*.infrastructure..",
                        ROOT + ".*.application.port..", ROOT + ".*.application.usecase.."
                ).check(PRODUCTION);
    }

    @Test
    void infrastructureDoesNotDependOnInboundAdaptersOrUseCaseImplementations() {
        noClasses().that().resideInAPackage(ROOT + ".*.infrastructure..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + ".*.api..", ROOT + ".*.application.usecase.."
                ).check(PRODUCTION);
    }

    @Test
    void publicApplicationContractsAreIndependentOfFrameworks() {
        classes().that().resideInAPackage(ROOT + ".*.application.api..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage("java..", ROOT + ".*.application.api..")
                .check(PRODUCTION);
    }

    @Test
    void modulesCommunicateThroughPublicApplicationContracts() {
        classes().that().resideInAPackage(ROOT + "..")
                .should(new ArchCondition<>("use only public contracts of other modules") {
                    @Override
                    public void check(JavaClass source, ConditionEvents events) {
                        String sourceModule = moduleOf(source);
                        if (!MODULES.contains(sourceModule)) {
                            return;
                        }
                        source.getDirectDependenciesFromSelf().forEach(dependency -> {
                            JavaClass target = dependency.getTargetClass();
                            if (!target.getPackageName().startsWith(ROOT + ".")) {
                                return;
                            }
                            String targetModule = moduleOf(target);
                            if (sourceModule.equals(targetModule)) {
                                return;
                            }
                            String contractPackage = ROOT + "." + targetModule + ".application.api";
                            if (!target.getPackageName().equals(contractPackage)
                                    && !target.getPackageName().startsWith(contractPackage + ".")) {
                                events.add(SimpleConditionEvent.violated(
                                        source, dependency.getDescription()));
                            }
                        });
                    }
                }).check(PRODUCTION);
    }

    @Test
    void featureModulesHaveNoDependencyCycles() {
        slices().matching(ROOT + ".(*)..")
                .should().beFreeOfCycles().check(PRODUCTION);
    }

    @Test
    void productionClassesHaveAnExplicitModuleAndLayer() {
        classes().that().resideInAPackage(ROOT + "..")
                .should(new ArchCondition<>("belong to bootstrap or a named module and layer") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        String relative = item.getPackageName().substring(ROOT.length() + 1);
                        String[] parts = relative.split("\\.");
                        boolean valid = parts[0].equals("bootstrap")
                                || parts.length >= 2 && MODULES.contains(parts[0])
                                && LAYERS.contains(parts[1]);
                        if (!valid) {
                            events.add(SimpleConditionEvent.violated(
                                    item, item.getName() + " has no approved module and layer"));
                        }
                    }
                }).check(PRODUCTION);
    }

    private static String moduleOf(JavaClass type) {
        String packageName = type.getPackageName();
        if (!packageName.startsWith(ROOT + ".")) {
            return "";
        }
        return packageName.substring(ROOT.length() + 1).split("\\.")[0];
    }
}
