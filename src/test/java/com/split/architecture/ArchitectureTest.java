package com.split.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.GeneralCodingRules;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The structure rules of the project, checked on every build. A rule that is broken fails the build with the class that
 * broke it, so a shortcut cannot slip in unnoticed. The allowed dependencies are written down here on purpose: adding
 * a new arrow between two features is a decision, and this file is where it is made.
 */
class ArchitectureTest {

    private static JavaClasses main;

    @BeforeAll
    static void importMainClasses() {
        main = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.split");
    }

    private static ArchRule onlyDependsOn(String feature, String... allowed) {
        String[] outside = java.util.stream.Stream.of("clip", "config", "editing", "identity", "mail", "media", "ping",
                "platform", "separation", "storage", "user", "voiceover", "melody").filter(f -> !f.equals(feature)
                        && !java.util.Arrays.asList(allowed).contains(f)).map(f -> "com.split." + f + "..")
                .toArray(String[]::new);
        return noClasses().that().resideInAPackage("com.split." + feature + "..").should().dependOnClassesThat(
                resideInAnyPackage(outside)).as("'" + feature + "' may depend only on " + java.util.Arrays.toString(allowed));
    }

    // ---- the direction of the arrows between features ------------------------------------------------------------

    @Test
    void featuresHaveNoCyclesBetweenThem() {
        slices().matching("com.split.(*)..").should().beFreeOfCycles().check(main);
    }

    @Test
    void leafPackagesDependOnAlmostNothing() {
        onlyDependsOn("user").check(main);
        onlyDependsOn("config").check(main);
        onlyDependsOn("ping").check(main);
        onlyDependsOn("storage", "config").check(main);
        onlyDependsOn("mail", "config").check(main);
        onlyDependsOn("media", "platform").check(main);
    }

    @Test
    void platformIsBelowTheFeatures() {
        onlyDependsOn("platform", "config", "storage").check(main);
    }

    @Test
    void identityDoesNotKnowTheClipFeatures() {
        onlyDependsOn("identity", "config", "mail", "platform", "user").check(main);
    }

    @Test
    void clipDoesNotKnowEditing() {
        onlyDependsOn("clip", "config", "identity", "mail", "media", "platform", "storage", "user").check(main);
    }

    @Test
    void separationUsesClipsThroughTheirPublicServices() {
        onlyDependsOn("separation", "clip", "config", "identity", "platform", "storage", "user").check(main);
    }

    @Test
    void voiceoverMakesClipsThroughTheirPublicServices() {
        onlyDependsOn("voiceover", "clip", "config", "identity", "platform", "storage", "user").check(main);
    }

    @Test
    void melodyMakesClipsThroughTheirPublicServices() {
        onlyDependsOn("melody", "clip", "config", "identity", "platform", "storage", "user").check(main);
    }

    @Test
    void soundLibraryDependsOnLittle() {
        onlyDependsOn("sound", "config", "platform", "storage").check(main);
    }

    // ---- layers inside the code --------------------------------------------------------------------------------

    @Test
    void controllersDoNotTouchRepositoriesOrEntities() {
        noClasses().that().haveSimpleNameEndingWith("Controller").should().dependOnClassesThat()
                .haveSimpleNameEndingWith("Repository")
                .because("a controller calls a service; the service owns the owner check and the transaction")
                .check(main);
        noClasses().that().haveSimpleNameEndingWith("Controller").should().dependOnClassesThat()
                .areAnnotatedWith(jakarta.persistence.Entity.class)
                .because("an entity must not leave the service layer: the API returns response records")
                .check(main);
    }

    @Test
    void controllersAreNotTransactional() {
        noClasses().that().haveSimpleNameEndingWith("Controller").should()
                .beAnnotatedWith(org.springframework.transaction.annotation.Transactional.class).check(main);
        noClasses().that().haveSimpleNameEndingWith("Controller").should().dependOnClassesThat()
                .areAssignableTo(org.springframework.transaction.PlatformTransactionManager.class).check(main);
    }

    /** The IDOR guard (design section D): a clip is loaded through its repository only by the clip feature and the job code (the queue, the job writer and the merge, which uses only the owner-checked lookup). */
    @Test
    void onlyTheClipFeatureAndTheJobCodeReadClipsThroughTheRepository() {
        noClasses().that().resideOutsideOfPackage("com.split.clip..")
                .and().doNotHaveFullyQualifiedName("com.split.editing.JobQueue")
                .and().doNotHaveFullyQualifiedName("com.split.editing.JobStateWriter")
                .and().doNotHaveFullyQualifiedName("com.split.editing.MergeService")
                .and().doNotHaveFullyQualifiedName("com.split.editing.MixService")   // loads every input with findOwned
                .should().dependOnClassesThat().haveFullyQualifiedName("com.split.clip.ClipRepository")
                .because("another class loading a clip by its id would skip the owner check").check(main);
    }

    @Test
    void entitiesStayInsideTheirFeatureAndAreNotPassedToTheWeb() {
        noClasses().that().resideInAPackage("com.split.platform..").should().dependOnClassesThat()
                .areAnnotatedWith(jakarta.persistence.Entity.class).check(main);
    }

    // ---- general code hygiene ----------------------------------------------------------------------------------

    @Test
    void noFieldInjection() {
        GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.check(main);
    }

    @Test
    void noStandardStreamsAndNoJavaUtilLogging() {
        GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS.check(main);
        GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING.check(main);
    }

    @Test
    void noGenericExceptionsAreThrownByHand() {
        GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS.check(main);
    }
}
