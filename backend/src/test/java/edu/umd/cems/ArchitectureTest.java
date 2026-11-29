package edu.umd.cems;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

class ArchitectureTest {
    private static final JavaClasses APPLICATION = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("edu.umd.cems");

    @Test
    void featurePackagesHaveNoCycles() {
        slices().matching("edu.umd.cems.(*)..")
                .should().beFreeOfCycles()
                .check(APPLICATION);
    }

    @Test
    void controllersUseServicesInsteadOfPersistence() {
        noClasses().that().haveSimpleNameEndingWith("Controller")
                .should().dependOnClassesThat()
                .resideInAnyPackage("edu.umd.cems.db..", "java.sql..", "org.springframework.jdbc..",
                        "org.springframework.data..", "jakarta.persistence..")
                .orShould().dependOnClassesThat().haveSimpleNameEndingWith("Repository")
                .check(APPLICATION);
    }
}
