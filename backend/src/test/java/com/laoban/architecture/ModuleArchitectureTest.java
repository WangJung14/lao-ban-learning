package com.laoban.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import static org.assertj.core.api.Assertions.assertThat;

import com.laoban.catalog.api.CatalogController;
import com.laoban.identity.api.AccountDeletionController;
import com.laoban.identity.api.LoginController;
import com.laoban.identity.api.PasswordChangeController;
import com.laoban.identity.api.PasswordResetController;
import com.laoban.identity.api.RegistrationController;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@AnalyzeClasses(packages = "com.laoban", importOptions = ImportOption.DoNotIncludeTests.class)
class ModuleArchitectureTest {
    @ArchTest
    static final ArchRule apiCannotAccessAdaptersOrImplementations =
            noClasses()
                    .that()
                    .resideInAPackage("..api..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..infrastructure..",
                            "..application.service..",
                            "..application.port.out..",
                            "org.springframework.jdbc..",
                            "jakarta.persistence..",
                            "org.springframework.mail..");

    @ArchTest
    static final ArchRule applicationDoesNotDependOnOuterLayers =
            noClasses()
                    .that()
                    .resideInAPackage("..application..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..api..",
                            "..infrastructure..",
                            "org.springframework.jdbc..",
                            "jakarta.persistence..",
                            "org.springframework.mail..",
                            "org.springframework.security.oauth2..",
                            "org.springframework.security.crypto..",
                            "java.sql..");

    @ArchTest
    static final ArchRule domainIsFrameworkIndependent =
            noClasses()
                    .that()
                    .resideInAPackage("..domain..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..application..",
                            "..api..",
                            "..infrastructure..",
                            "org.springframework..",
                            "jakarta..",
                            "java.sql..");

    @ArchTest
    static final ArchRule adaptersCannotDependOnControllers =
            noClasses()
                    .that()
                    .resideInAPackage("..infrastructure..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("..api..", "..application.service..");

    @ArchTest
    static final ArchRule auditDoesNotDependOnContentOrIngestion =
            noClasses()
                    .that()
                    .resideInAPackage("..audit..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("..content..", "..ingestion..");

    @ArchTest
    static final ArchRule ingestionUsesContentInputPorts =
            noClasses()
                    .that()
                    .resideInAPackage("..ingestion..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..content.application.port.out..",
                            "..content.application.service..",
                            "..content.infrastructure..",
                            "..content.api..");

    @ArchTest
    static final ArchRule contentDoesNotDependOnMedia =
            noClasses()
                    .that()
                    .resideInAPackage("..content..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("..media..");

    @ArchTest
    static final ArchRule mediaDoesNotUseContentInternals =
            noClasses()
                    .that()
                    .resideInAPackage("..media..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..content.application.service..",
                            "..content.infrastructure..",
                            "..content.api..",
                            "..content.domain..");

    @ArchTest
    static final ArchRule mediaApplicationDoesNotSerializeJson =
            noClasses()
                    .that()
                    .resideInAPackage("..media.application..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.fasterxml.jackson..");

    @ArchTest
    static final ArchRule catalogDoesNotDependOnRelease =
            noClasses()
                    .that()
                    .resideInAPackage("com.laoban.catalog..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.laoban.release..");

    @ArchTest
    static final ArchRule releaseUsesOnlyCatalogAndMediaInputContracts =
            noClasses()
                    .that()
                    .resideInAPackage("com.laoban.release..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.laoban.catalog.api..",
                            "com.laoban.catalog.domain..",
                            "com.laoban.catalog.application.model..",
                            "com.laoban.catalog.application.port.out..",
                            "com.laoban.catalog.application.service..",
                            "com.laoban.catalog.infrastructure..",
                            "com.laoban.media.api..",
                            "com.laoban.media.domain..",
                            "com.laoban.media.application.model..",
                            "com.laoban.media.application.port.out..",
                            "com.laoban.media.application.service..",
                            "com.laoban.media.infrastructure..");

    @ArchTest
    static final ArchRule releaseInternalsArePrivate =
            noClasses()
                    .that()
                    .resideOutsideOfPackage("com.laoban.release..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "com.laoban.release.api..",
                            "com.laoban.release.domain..",
                            "com.laoban.release.application.port.out..",
                            "com.laoban.release.application.service..",
                            "com.laoban.release.infrastructure..");

    @ArchTest
    static final ArchRule learningApplicationDoesNotSerializeJson =
            noClasses()
                    .that()
                    .resideInAPackage("..learning.application..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.fasterxml.jackson..");

    @ArchTest
    static final ArchRule featureModulesHaveNoCycles =
            slices().matching("com.laoban.(*)..").should().beFreeOfCycles();

    @Test
    void businessControllersInjectOnlyInputInterfaces() {
        for (Class<?> controller :
                List.of(
                        RegistrationController.class,
                        LoginController.class,
                        PasswordResetController.class,
                        PasswordChangeController.class,
                        AccountDeletionController.class,
                        CatalogController.class,
                        com.laoban.content.api.CurriculumController.class,
                        com.laoban.content.api.LevelController.class,
                        com.laoban.content.api.TopicController.class,
                        com.laoban.content.api.VocabularyController.class,
                        com.laoban.content.api.CharacterController.class,
                        com.laoban.content.api.RevisionController.class,
                        com.laoban.ingestion.api.ImportController.class,
                        com.laoban.ingestion.api.ImportValidationController.class,
                        com.laoban.ingestion.api.ImportJobController.class,
                        com.laoban.audit.api.AuditController.class,
                        com.laoban.media.api.MediaUploadController.class,
                        com.laoban.media.api.MediaAssetController.class,
                        com.laoban.media.api.MediaAssociationController.class,
                        com.laoban.release.api.ReleaseValidationController.class,
                        com.laoban.release.api.ReleaseCommandController.class,
                        com.laoban.catalog.api.DictionaryController.class,
                        com.laoban.media.api.PublicMediaController.class,
                        com.laoban.offline.api.OfflinePackageController.class,
                        com.laoban.learning.api.D1AuthoringController.class)) {
            assertThat(controller.isAnnotationPresent(RestController.class)).isTrue();
            assertThat(controller.getConstructors()).hasSize(1);
            assertThat(controller.getConstructors()[0].getParameterTypes())
                    .hasSize(1)
                    .allSatisfy(
                            type -> {
                                assertThat(type.isInterface()).isTrue();
                                assertThat(type.getPackageName()).endsWith(".application.port.in");
                            });
        }
    }
}
