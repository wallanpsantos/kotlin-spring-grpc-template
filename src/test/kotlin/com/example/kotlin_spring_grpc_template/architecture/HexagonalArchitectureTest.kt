package com.example.kotlin_spring_grpc_template.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.base.DescribedPredicate.alwaysTrue
import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaModifier
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.core.importer.Location
import com.tngtech.archunit.core.importer.Locations
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.junit.LocationProvider
import com.tngtech.archunit.lang.ArchCondition
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.ConditionEvents
import com.tngtech.archunit.lang.SimpleConditionEvent
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import com.tngtech.archunit.library.GeneralCodingRules
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices

/**
 * Governança arquitetural do template Hexagonal (Ports & Adapters).
 *
 * Notas para Kotlin:
 * - Ao criar um novo projeto, altere apenas a declaração `package` na linha 1.
 * - Evite funções ou constantes top-level fora de `..mappers..` (elas geram classes `*Kt`
 *   que violam as regras de sufixo); use `private companion object` dentro da classe.
 */
@AnalyzeClasses(
    locations = [HexagonalArchitectureTest.BasePackageLocationProvider::class],
    importOptions = [
        ImportOption.DoNotIncludeTests::class,
        ImportOption.DoNotIncludeJars::class,
    ],
)
class HexagonalArchitectureTest {

    private val basePackage =
        HexagonalArchitectureTest::class.java.packageName.removeSuffix(".architecture")
    private val sharedPackage = "$basePackage.shared.."
    private val domainExceptionFqn = "$basePackage.shared.domain.DomainException"

    class BasePackageLocationProvider : LocationProvider {
        override fun get(testClass: Class<*>): Set<Location> {
            val resolvedBasePackage = testClass.packageName.removeSuffix(".architecture")
            return Locations.ofPackage(resolvedBasePackage)
        }
    }

    // =========================================================================
    // 1. CAMADAS HEXAGONAIS E CONTENÇÃO ESTRUTURAL
    // =========================================================================

    @ArchTest
    val hexagonalLayersShouldBeRespected: ArchRule = layeredArchitecture()
        .consideringOnlyDependenciesInLayers()
        .withOptionalLayers(true)
        .layer("Domain").definedBy("..domain..")
        .layer("Application").definedBy("..application..")
        .layer("Driver").definedBy("..driver..")
        .layer("Driven").definedBy("..driven..")
        .layer("Config").definedBy("..config..")
        .whereLayer("Domain").mayOnlyBeAccessedByLayers("Application", "Driven", "Config")
        .whereLayer("Application").mayOnlyBeAccessedByLayers("Driver", "Driven", "Config")
        .whereLayer("Driver").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Driven").mayOnlyBeAccessedByLayers("Config")
        .whereLayer("Config").mayNotBeAccessedByAnyLayer()
        .ensureAllClassesAreContainedInArchitectureIgnoring(basePackage)
        .because("todas as classes fora da raiz devem pertencer a uma camada hexagonal válida e respeitar a direção das dependências")

    // =========================================================================
    // 2. PUREZA DO CORE (DOMAIN, APPLICATION E SHARED — KOTLIN 2.x E JAVA 21+)
    // =========================================================================

    @ArchTest
    val domainShouldBePure: ArchRule = classes()
        .that().resideInAPackage("..domain..")
        .should().onlyDependOnClassesThat(
            primitiveOrPrimitiveArray()
                .or(allowedJavaIoMarkers())
                .or(
                    resideInAnyPackage(
                        "..domain..",
                        "java.lang..",
                        "java.util..",
                        "java.time..",
                        "java.math..",
                        "kotlin..",
                        "org.jetbrains.annotations..",
                        "org.jspecify.annotations..",
                    ),
                ),
        )
        .because("a camada domain deve ser 100% pura (zero Spring, JPA, Jackson ou bibliotecas externas)")

    @ArchTest
    val applicationShouldOnlyDependOnDomainAndStdlib: ArchRule = classes()
        .that().resideInAPackage("..application..")
        .should().onlyDependOnClassesThat(
            primitiveOrPrimitiveArray()
                .or(allowedJavaIoMarkers())
                .or(
                    resideInAnyPackage(
                        "..application..",
                        "..domain..",
                        "java.lang..",
                        "java.util..",
                        "java.time..",
                        "java.math..",
                        "kotlin..",
                        "org.jetbrains.annotations..",
                        "org.jspecify.annotations..",
                    ),
                ),
        )
        .because("a camada application só pode orquestrar o domain e contratos puros (sem Spring, drivers ou drivens)")

    @ArchTest
    val sharedKernelShouldBePureAndIndependent: ArchRule = classes()
        .that().resideInAPackage(sharedPackage)
        .should().onlyDependOnClassesThat(
            primitiveOrPrimitiveArray()
                .or(allowedJavaIoMarkers())
                .or(
                    resideInAnyPackage(
                        sharedPackage,
                        "java.lang..",
                        "java.util..",
                        "java.time..",
                        "java.math..",
                        "kotlin..",
                        "org.jetbrains.annotations..",
                        "org.jspecify.annotations..",
                    ),
                ),
        )
        .allowEmptyShould(true)
        .because("o kernel shared não pode depender de nenhum módulo de negócio, config global ou framework")

    // =========================================================================
    // 3. FRONTEIRAS FINAS DE DRIVER E DRIVEN
    // =========================================================================

    @ArchTest
    val driversShouldOnlyInteractThroughInputPorts: ArchRule = noClasses()
        .that().resideInAPackage("..driver..")
        .should().dependOnClassesThat()
        .resideInAnyPackage(
            "..driven..",
            "..application.usecases..",
            "..application.ports.out..",
            "..domain..",
            "..config..",
        )
        .allowEmptyShould(true)
        .because("driving adapters devem acionar apenas application.ports.in (e paginação pura), sem acoplar a domain, usecases, ports.out, drivens ou config")

    @ArchTest
    val drivensShouldNotDependOnDriversUsecasesInputPortsOrConfig: ArchRule = noClasses()
        .that().resideInAPackage("..driven..")
        // Se liberar um adaptador síncrono inter-módulo em monólito modular na regra 4,
        // extraia "..application.ports.in.." para uma regra dedicada com
        // .and().resideOutsideOfPackage("$basePackage.order.driven.product..")
        // mantendo este bloqueio ativo contra "..driver..", "..application.usecases.." e "..config..".
        .should().dependOnClassesThat()
        .resideInAnyPackage(
            "..driver..",
            "..application.usecases..",
            "..application.ports.in..",
            "..config..",
        )
        .allowEmptyShould(true)
        .because("driven adapters devem implementar apenas application.ports.out, sem conhecer drivers, usecases, ports.in ou config")

    // =========================================================================
    // 4. ISOLAMENTO ENTRE MÓDULOS (BOUNDED CONTEXTS), CONFIG GLOBAL E ZERO CICLOS
    // =========================================================================

    @ArchTest
    val featureModulesAndGlobalConfigShouldNotDependOnEachOther: ArchRule = slices()
        .matching("$basePackage.(*)..")
        .should().notDependOnEachOther()
        .ignoreDependency(alwaysTrue(), resideInAPackage(sharedPackage))
        // Exceção controlada para monólito modular (também ajuste a regra 3 acima):
        // .ignoreDependency(
        //     resideInAPackage("$basePackage.order.driven.product.."),
        //     resideInAPackage("$basePackage.product.application.ports.in.."),
        // )
        .allowEmptyShould(true)
        .because("módulos de negócio e o config global devem ser isolados entre si; apenas shared pode ser consumido transversalmente")

    @ArchTest
    val modulesShouldBeFreeOfCycles: ArchRule = slices()
        .matching("$basePackage.(*)..")
        .should().beFreeOfCycles()
        .allowEmptyShould(true)
        .because("dependências cíclicas entre módulos ou pacotes raiz inviabilizam manutenção e extração futura")

    // =========================================================================
    // 5. CONVENÇÕES ESTRUTURAIS E BLINDAGEM KOTLIN / JAVA / JPA / SPRING
    // =========================================================================

    @ArchTest
    val usecasesShouldImplementInputPortAndHaveNoFrameworkAnnotations: ArchRule = classes()
        .that().resideInAPackage("..application.usecases..")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().haveSimpleNameEndingWith("UseCase")
        .andShould().implement(resideInAPackage("..application.ports.in.."))
        .andShould().notBeAnnotatedWith("org.springframework.stereotype.Service")
        .andShould().notBeAnnotatedWith("org.springframework.stereotype.Component")
        .andShould().notBeAnnotatedWith("org.springframework.transaction.annotation.Transactional")
        .andShould().notBeAnnotatedWith("jakarta.transaction.Transactional")
        .allowEmptyShould(true)
        .because("UseCases devem implementar uma InputPort e ser registrados via config/beans, sem anotações de framework")

    @ArchTest
    val inputPortsShouldBeInterfaces: ArchRule = classes()
        .that().resideInAPackage("..application.ports.in")
        .and(realTopLevelClass())
        .should().beInterfaces()
        .andShould().haveSimpleNameEndingWith("InputPort")
        .allowEmptyShould(true)
        .because("contratos diretamente em ports.in devem ser interfaces terminadas em InputPort (commands/queries/results ficam em subpacotes)")

    @ArchTest
    val outputPortInterfacesShouldFollowNamingConvention: ArchRule = classes()
        .that().resideInAPackage("..application.ports.out..")
        .and(realTopLevelClass())
        .and().areInterfaces()
        .should().haveSimpleNameEndingWith("Port")
        .allowEmptyShould(true)
        .because("interfaces de saída em ports.out (incluindo shared.application.ports.out) devem terminar com o sufixo Port")

    @ArchTest
    val commandsShouldFollowNaming: ArchRule = classes()
        .that().resideInAPackage("..application.ports.in.commands..")
        .and(realTopLevelClass())
        .should().haveSimpleNameEndingWith("Command")
        .allowEmptyShould(true)
        .because("contratos de escrita em ports.in.commands devem terminar com Command")

    @ArchTest
    val queriesShouldFollowNaming: ArchRule = classes()
        .that().resideInAPackage("..application.ports.in.queries..")
        .and(realTopLevelClass())
        .should().haveSimpleNameEndingWith("Query")
        .allowEmptyShould(true)
        .because("contratos de leitura em ports.in.queries devem terminar com Query")

    @ArchTest
    val resultsShouldFollowNaming: ArchRule = classes()
        .that().resideInAPackage("..application.ports.in.results..")
        .and(realTopLevelClass())
        .should().haveSimpleNameEndingWith("Result")
        .allowEmptyShould(true)
        .because("contratos de retorno em ports.in.results devem terminar com Result")

    @ArchTest
    val webControllersShouldBeProperlyPlacedAndNamed: ArchRule = classes()
        .that().resideInAPackage("..driver.web.controllers..")
        .and(realTopLevelClass())
        .should().beAnnotatedWith("org.springframework.web.bind.annotation.RestController")
        .andShould().haveSimpleNameEndingWith("Controller")
        .allowEmptyShould(true)
        .because("controllers REST devem ficar em driver.web.controllers, usar @RestController e terminar com Controller")

    @ArchTest
    val httpControllersShouldOnlyLiveInDriverWeb: ArchRule = classes()
        .that().areAnnotatedWith("org.springframework.web.bind.annotation.RestController")
        .or().areAnnotatedWith("org.springframework.stereotype.Controller")
        .should().resideInAPackage("..driver.web.controllers..")
        .allowEmptyShould(true)
        .because("controllers HTTP (@RestController/@Controller) não podem vazar para fora de driver.web.controllers")

    @ArchTest
    val grpcServicesShouldBeProperlyPlacedAndNamed: ArchRule = classes()
        .that().resideInAPackage("..driver.grpc.services..")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().beAssignableTo("io.grpc.BindableService")
        .andShould().haveSimpleNameEndingWith("GrpcService")
        .allowEmptyShould(true)
        .because("serviços gRPC em driver.grpc.services devem implementar io.grpc.BindableService e terminar com GrpcService")

    @ArchTest
    val grpcBindableServicesShouldOnlyLiveInDriverGrpc: ArchRule = classes()
        .that().areAssignableTo("io.grpc.BindableService")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().resideInAPackage("..driver.grpc.services..")
        .andShould().haveSimpleNameEndingWith("GrpcService")
        .allowEmptyShould(true)
        .because("serviços gRPC (io.grpc.BindableService) não podem vazar para fora de driver.grpc.services")

    @ArchTest
    val nonGrpcAdaptersShouldNotDependOnGrpcOrProtobuf: ArchRule = noClasses()
        .that().resideInAnyPackage("..driver.web..", "..driven.postgres..")
        .should().dependOnClassesThat()
        .resideInAnyPackage("io.grpc..", "com.google.protobuf..", "..contracts..")
        .allowEmptyShould(true)
        .because("adaptadores HTTP e PostgreSQL não podem depender diretamente de tipos gRPC, Protobuf ou contratos IDL externos")

    @ArchTest
    val messagingConsumersShouldFollowNaming: ArchRule = classes()
        .that().resideInAPackage("..driver..consumers..")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().haveSimpleNameEndingWith("Consumer")
        .allowEmptyShould(true)
        .because("consumers em driver.<tech>.consumers devem terminar com o sufixo Consumer")

    @ArchTest
    val schedulersShouldFollowNaming: ArchRule = classes()
        .that().resideInAPackage("..driver.scheduler..")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().haveSimpleNameEndingWith("Scheduler")
        .allowEmptyShould(true)
        .because("jobs agendados de negócio em driver.scheduler devem terminar com o sufixo Scheduler")

    @ArchTest
    val scheduledMethodsShouldOnlyLiveInDriverSchedulerOrOutbox: ArchRule = methods()
        .that().areAnnotatedWith("org.springframework.scheduling.annotation.Scheduled")
        .or().areAnnotatedWith("org.springframework.scheduling.annotation.Schedules")
        .should().beDeclaredInClassesThat()
        .resideInAnyPackage("..driver.scheduler..", "..driven..outbox..")
        .allowEmptyShould(true)
        .because("métodos @Scheduled devem ficar em driver.scheduler (gatilhos de negócio) ou driven.<tech>.outbox (relay de infraestrutura)")

    @ArchTest
    val drivenAdaptersShouldImplementOutputPorts: ArchRule = classes()
        .that().resideInAPackage("..driven..adapters..")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().haveSimpleNameEndingWith("Adapter")
        .andShould().implement(resideInAPackage("..application.ports.out.."))
        .allowEmptyShould(true)
        .because("adaptadores em driven.<tech>.adapters devem implementar uma OutputPort")

    @ArchTest
    val messagingPublishersShouldFollowNaming: ArchRule = classes()
        .that().resideInAPackage("..driven..publishers..")
        .and(realTopLevelClass())
        .and().areNotInterfaces()
        .and().doNotHaveModifier(JavaModifier.ABSTRACT)
        .should().haveSimpleNameEndingWith("Publisher")
        .allowEmptyShould(true)
        .because("publishers em driven.<tech>.publishers devem terminar com o sufixo Publisher (atuando como relay de Outbox ou implementando ports.out.messaging)")

    @ArchTest
    val mappersShouldFollowNamingForJavaAndKotlin: ArchRule = classes()
        .that().resideInAPackage("..mappers..")
        .and(realTopLevelClass())
        .should().haveSimpleNameEndingWith("Mapper")
        .orShould().haveSimpleNameEndingWith("MapperKt")
        .orShould().haveSimpleNameEndingWith("MapperImpl")
        .allowEmptyShould(true)
        .because("mappers devem seguir nomenclatura consistente em Java (estático/MapStruct) e Kotlin (*Kt)")

    @ArchTest
    val jpaTypesShouldStayInDrivenAndNeverBeRecordsOrKotlinDataClasses: ArchRule = classes()
        .that().areAnnotatedWith("jakarta.persistence.Entity")
        .or().areAnnotatedWith("jakarta.persistence.Embeddable")
        .or().areAnnotatedWith("jakarta.persistence.MappedSuperclass")
        .should().resideInAPackage("..driven..")
        .andShould().notBeAssignableTo(Record::class.java)
        .andShould(notBeKotlinDataClass())
        .allowEmptyShould(true)
        .because("tipos JPA devem ficar isolados em driven e ser classes mutáveis comuns (nunca Java record nem Kotlin data class)")

    @ArchTest
    val jpaEntitiesShouldFollowNaming: ArchRule = classes()
        .that().areAnnotatedWith("jakarta.persistence.Entity")
        .should().haveSimpleNameEndingWith("Entity")
        .allowEmptyShould(true)
        .because("entidades JPA (@Entity) devem terminar com o sufixo Entity")

    @ArchTest
    val domainExceptionsShouldExtendSharedDomainException: ArchRule = classes()
        .that().resideInAPackage("..domain.exceptions..")
        .and(realTopLevelClass())
        .should().beAssignableTo(domainExceptionFqn)
        .andShould().beAssignableTo(RuntimeException::class.java)
        .andShould().haveSimpleNameEndingWith("Exception")
        .allowEmptyShould(true)
        .because("exceções em domain.exceptions devem estender shared.domain.DomainException (unchecked) para mapeamento consistente no GlobalExceptionHandler")

    // =========================================================================
    // 6. HIGIENE GERAL DE CÓDIGO
    // =========================================================================

    @ArchTest
    val noFieldInjection: ArchRule =
        GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION.allowEmptyShould(true)

    @ArchTest
    val noStandardStreams: ArchRule =
        GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS.allowEmptyShould(true)

    @ArchTest
    val noJavaUtilLogging: ArchRule =
        GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING.allowEmptyShould(true)

    @ArchTest
    val noGenericExceptions: ArchRule =
        GeneralCodingRules.NO_CLASSES_SHOULD_THROW_GENERIC_EXCEPTIONS.allowEmptyShould(true)

    // =========================================================================
    // PREDICADOS E CONDIÇÕES CUSTOMIZADAS
    // =========================================================================

    private fun realTopLevelClass(): DescribedPredicate<JavaClass> =
        DescribedPredicate.describe("real top-level class (excluding package-info and synthetic classes)") { javaClass ->
            javaClass.isTopLevelClass &&
                    javaClass.simpleName != "package-info" &&
                    !javaClass.modifiers.contains(JavaModifier.SYNTHETIC)
        }

    private fun primitiveOrPrimitiveArray(): DescribedPredicate<JavaClass> =
        DescribedPredicate.describe("primitive or primitive array") { javaClass ->
            javaClass.isPrimitive || (javaClass.isArray && javaClass.baseComponentType.isPrimitive)
        }

    private fun allowedJavaIoMarkers(): DescribedPredicate<JavaClass> =
        DescribedPredicate.describe("java.io.Serializable or java.io.Serial") { javaClass ->
            javaClass.name == "java.io.Serializable" || javaClass.name == "java.io.Serial"
        }

    private fun notBeKotlinDataClass(): ArchCondition<JavaClass> =
        object : ArchCondition<JavaClass>("not be a Kotlin data class") {
            override fun check(javaClass: JavaClass, events: ConditionEvents) {
                val hasComponent1 = javaClass.methods.any {
                    it.name == "component1" && it.rawParameterTypes.isEmpty()
                }
                val hasCopy = javaClass.methods.any {
                    it.name == "copy\$default" || it.name == "copy"
                }

                if (hasComponent1 && hasCopy) {
                    events.add(
                        SimpleConditionEvent.violated(
                            javaClass,
                            "Class ${javaClass.name} é uma Kotlin data class (gera component1/copy). " +
                                    "Use 'class' comum para tipos JPA para evitar equals/hashCode quebrados e lazy loading acidental.",
                        ),
                    )
                }
            }
        }
}
