package com.example.nutriuniv.common.config;

import com.example.nutriuniv.common.exception.ErrorCode;
import com.example.nutriuniv.common.response.ErrorResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.jackson.ModelResolver;
import io.swagger.v3.core.jackson.TypeNameResolver;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
public class SwaggerConfig {

    private static final String BASE_PACKAGE = "com.example.nutriuniv";
    private static final String REF_PREFIX = "#/components/schemas/";
    private static final String ERROR_ENVELOPE = "ErrorEnvelope";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info().title("NutriUniv API").description(
                        "응답 필드: required 에 든 필드는 값이 null 이어도 키가 늘 온다. "
                                + "null 이 올 수 있는 필드만 타입에 null 이 들어 있다(그 밖의 필드는 null 이 오지 않음).\n\n"
                                + "오류: 모든 API 의 4xx · 5xx 본문은 " + ERROR_ENVELOPE + "(isSuccess=false, data=ErrorResponse). "
                                + "data.code 허용값과 HTTP 상태는 ErrorResponse.code 설명에 있다."))
                .addSecurityItem(new SecurityRequirement().addList("Bearer"))
                .components(new Components()
                        .addSecuritySchemes("Bearer", new SecurityScheme()
                                .name("Bearer")
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }

    /**
     * 스키마 이름: 중첩 클래스는 바깥 클래스 이름을 앞에 붙인다(PopularRequestResponse.Item → PopularRequestResponseItem).
     * 그냥 두면 Item(16곳) · CategoryInfo(5곳) 처럼 이름이 같은 클래스가 스키마 하나로 합쳐져 나머지 응답 모양이 가려진다.
     * springdoc 기본 ModelResolver 를 같은 클래스로 바꿔 끼운다(ModelConverterRegistrar 가 같은 클래스면 교체).
     */
    @Bean
    public ModelResolver modelResolver() {
        return new ModelResolver(Json31.mapper(), new NestedTypeNameResolver()).openapi31(true);
    }

    /**
     * 응답 스키마 정리.
     * <ul>
     *   <li>요청 본문 · 파라미터에 쓰이지 않는 스키마의 필드를 모두 required 로 — Jackson 이 null 도 키째 내보내므로
     *       (@JsonInclude 로 빼는 필드만 예외)</li>
     *   <li>@Schema(nullable = true) 가 붙은 필드는 타입에 null 을 더한다(OpenAPI 3.1 은 nullable 대신 type 배열)</li>
     *   <li>ErrorResponse · ErrorEnvelope 스키마를 더하고 code 허용값(ErrorCode 전부)과 상태를 적는다</li>
     *   <li>오류 응답이 적혀 있지 않은 API 마다 「default」 응답으로 ErrorEnvelope 를 단다</li>
     * </ul>
     */
    @Bean
    public OpenApiCustomizer responseSchemaCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            Map<String, Schema> schemas = openApi.getComponents().getSchemas();
            addErrorSchemas(openApi, schemas);
            markRequired(openApi, schemas);
            markNullable(schemas);
        };
    }

    // ── 스키마 이름 ──

    static final class NestedTypeNameResolver extends TypeNameResolver {
        @Override
        protected String getNameOfClass(Class<?> cls) {
            return schemaName(cls);
        }
    }

    static String schemaName(Class<?> cls) {
        Class<?> outer = cls.getEnclosingClass();
        return outer == null ? cls.getSimpleName() : schemaName(outer) + cls.getSimpleName();
    }

    // ── 오류 응답 ──

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void addErrorSchemas(OpenAPI openApi, Map<String, Schema> schemas) {
        ModelConverters.getInstance(true).read(ErrorResponse.class).forEach(schemas::putIfAbsent);
        Schema error = schemas.get(ErrorResponse.class.getSimpleName());
        if (error != null && error.getProperties() != null && error.getProperties().get("code") instanceof Schema code) {
            code.setEnum(Arrays.stream(ErrorCode.values()).map(Enum::name).collect(Collectors.toList()));
            code.setDescription("오류 코드. 값마다 HTTP 상태 · 기본 문구:\n\n" + Arrays.stream(ErrorCode.values())
                    .map(c -> "- `" + c.name() + "` (" + c.getHttpStatus().value() + ") " + c.getMessage())
                    .collect(Collectors.joining("\n")));
        }
        Schema envelope = new Schema().type("object")
                .addProperty("isSuccess", new Schema().type("boolean").description("오류면 false"))
                .addProperty("data", new Schema().$ref(REF_PREFIX + ErrorResponse.class.getSimpleName()))
                .description("모든 4xx · 5xx 응답 본문");
        schemas.putIfAbsent(ERROR_ENVELOPE, envelope);

        ApiResponse fallback = new ApiResponse()
                .description("오류 — data.code 로 구분(ErrorResponse.code 참고)")
                .content(new Content().addMediaType("application/json",
                        new MediaType().schema(new Schema().$ref(REF_PREFIX + ERROR_ENVELOPE))));
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().values().forEach(path -> path.readOperations().forEach(op -> {
            if (op.getResponses() != null && op.getResponses().getDefault() == null
                    && op.getResponses().keySet().stream().noneMatch(k -> k.startsWith("4") || k.startsWith("5"))) {
                op.getResponses().setDefault(fallback);
            }
        }));
    }

    // ── 필수 표시 ──

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void markRequired(OpenAPI openApi, Map<String, Schema> schemas) {
        Set<String> requestSide = reachable(schemas, requestRoots(openApi));
        Map<String, Set<String>> omittable = omittableProperties();
        Map<String, Boolean> generic = genericClassNames();
        schemas.forEach((name, schema) -> {
            if (requestSide.contains(name) || schema.getProperties() == null || schema.getProperties().isEmpty()) {
                return;
            }
            Set<String> skip = omittable.getOrDefault(name, Set.of());
            if (skip.isEmpty()) {
                // 제네릭 클래스(CommonResponse<T>)는 스키마 이름이 CommonResponseXxx 로 붙는다
                for (Map.Entry<String, Boolean> g : generic.entrySet()) {
                    if (name.startsWith(g.getKey()) && omittable.containsKey(g.getKey())) {
                        skip = omittable.get(g.getKey());
                        break;
                    }
                }
            }
            Set<String> required = new LinkedHashSet<>(schema.getRequired() == null ? List.of() : schema.getRequired());
            for (Object prop : schema.getProperties().keySet()) {
                if (!skip.contains(prop)) {
                    required.add((String) prop);
                }
            }
            schema.setRequired(new ArrayList<>(required));
        });
    }

    // ── null 표시 ──

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void markNullable(Map<String, Schema> schemas) {
        Map<String, Set<String>> nullable = annotatedNullable();
        schemas.forEach((name, schema) -> {
            Set<String> props = nullable.get(name);
            if (props == null || schema.getProperties() == null) {
                return;
            }
            Map<String, Schema> properties = schema.getProperties();
            for (String prop : props) {
                Schema property = properties.get(prop);
                if (property != null) {
                    properties.put(prop, allowNull(property));
                }
            }
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema allowNull(Schema property) {
        property.setNullable(null);
        if (property.get$ref() != null) {
            Schema wrapped = new Schema().anyOf(new ArrayList<>(List.of(
                    new Schema().$ref(property.get$ref()), new Schema().types(new LinkedHashSet<>(List.of("null"))))));
            wrapped.setDescription(property.getDescription());
            return wrapped;
        }
        Set<String> types = new LinkedHashSet<>();
        if (property.getTypes() != null) {
            types.addAll(property.getTypes());
        }
        if (property.getType() != null) {
            types.add(property.getType());
        }
        types.add("null");
        property.setTypes(types);
        if (property.getEnum() != null && !property.getEnum().contains(null)) {
            List values = new ArrayList(property.getEnum());
            values.add(null);
            property.setEnum(values);
        }
        return property;
    }

    /** 스키마 이름 → @Schema(nullable = true) 가 붙은 필드. */
    private static Map<String, Set<String>> annotatedNullable() {
        Map<String, Set<String>> out = new HashMap<>();
        for (Class<?> cls : projectClasses()) {
            Set<String> props = new HashSet<>();
            for (Field f : cls.getDeclaredFields()) {
                io.swagger.v3.oas.annotations.media.Schema doc = f.getAnnotation(io.swagger.v3.oas.annotations.media.Schema.class);
                if (!Modifier.isStatic(f.getModifiers()) && doc != null && doc.nullable()) {
                    props.add(propertyName(f));
                }
            }
            if (!props.isEmpty()) {
                out.put(schemaName(cls), props);
            }
        }
        return out;
    }

    private static String propertyName(Field f) {
        JsonProperty renamed = f.getAnnotation(JsonProperty.class);
        return renamed != null && !renamed.value().isEmpty() ? renamed.value() : f.getName();
    }

    /** 요청 본문 · 파라미터가 가리키는 스키마 이름. */
    private static Set<String> requestRoots(OpenAPI openApi) {
        Set<String> roots = new HashSet<>();
        if (openApi.getPaths() == null) {
            return roots;
        }
        openApi.getPaths().values().forEach(path -> {
            List<Parameter> shared = path.getParameters() == null ? List.of() : path.getParameters();
            shared.forEach(p -> collectRefs(p.getSchema(), roots));
            for (Operation op : path.readOperations()) {
                if (op.getParameters() != null) {
                    op.getParameters().forEach(p -> collectRefs(p.getSchema(), roots));
                }
                if (op.getRequestBody() != null && op.getRequestBody().getContent() != null) {
                    op.getRequestBody().getContent().values().forEach(m -> collectRefs(m.getSchema(), roots));
                }
            }
        });
        return roots;
    }

    @SuppressWarnings("rawtypes")
    private static Set<String> reachable(Map<String, Schema> schemas, Set<String> roots) {
        Set<String> seen = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>(roots);
        while (!todo.isEmpty()) {
            String name = todo.pop();
            if (!seen.add(name)) {
                continue;
            }
            Set<String> next = new HashSet<>();
            collectRefs(schemas.get(name), next);
            todo.addAll(next);
        }
        return seen;
    }

    @SuppressWarnings("rawtypes")
    private static void collectRefs(Schema schema, Set<String> out) {
        if (schema == null) {
            return;
        }
        if (schema.get$ref() != null && schema.get$ref().startsWith(REF_PREFIX)) {
            out.add(schema.get$ref().substring(REF_PREFIX.length()));
        }
        if (schema.getProperties() != null) {
            ((Map<String, Schema>) schema.getProperties()).values().forEach(s -> collectRefs(s, out));
        }
        collectRefs(schema.getItems(), out);
        if (schema.getAdditionalProperties() instanceof Schema extra) {
            collectRefs(extra, out);
        }
        for (Collection<Schema> group : Arrays.asList(schema.getAllOf(), schema.getAnyOf(), schema.getOneOf())) {
            if (group != null) {
                group.forEach(s -> collectRefs(s, out));
            }
        }
    }

    /** 스키마 이름 → @JsonInclude 로 빠질 수 있는 필드. */
    private static Map<String, Set<String>> omittableProperties() {
        Map<String, Set<String>> out = new HashMap<>();
        for (Class<?> cls : projectClasses()) {
            boolean classLevel = omits(cls.getAnnotation(JsonInclude.class));
            Set<String> props = new HashSet<>();
            for (Field f : cls.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                if (classLevel || omits(f.getAnnotation(JsonInclude.class))) {
                    props.add(propertyName(f));
                }
            }
            if (!props.isEmpty()) {
                out.put(schemaName(cls), props);
            }
        }
        return out;
    }

    private static Map<String, Boolean> genericClassNames() {
        Map<String, Boolean> out = new HashMap<>();
        for (Class<?> cls : projectClasses()) {
            if (cls.getTypeParameters().length > 0) {
                out.put(schemaName(cls), true);
            }
        }
        return out;
    }

    private static boolean omits(JsonInclude include) {
        return include != null && include.value() != JsonInclude.Include.ALWAYS
                && include.value() != JsonInclude.Include.USE_DEFAULTS;
    }

    private static volatile List<Class<?>> projectClasses;

    /** 프로젝트의 모든 클래스(중첩 포함). 문서를 만들 때 한 번만 읽는다. */
    private static List<Class<?>> projectClasses() {
        if (projectClasses != null) {
            return projectClasses;
        }
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
                return true;
            }
        };
        scanner.addIncludeFilter((reader, factory) -> true);
        ClassLoader loader = SwaggerConfig.class.getClassLoader();
        List<Class<?>> classes = new ArrayList<>();
        scanner.findCandidateComponents(BASE_PACKAGE).forEach(bd -> {
            try {
                classes.add(ClassUtils.forName(bd.getBeanClassName(), loader));
            } catch (ClassNotFoundException | LinkageError ignored) {
                // 문서용 — 읽지 못한 클래스는 건너뛴다
            }
        });
        projectClasses = classes;
        return classes;
    }
}
