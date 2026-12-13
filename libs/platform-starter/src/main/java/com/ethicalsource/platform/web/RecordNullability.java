package com.ethicalsource.platform.web;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.annotation.Annotation;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import tools.jackson.databind.JavaType;

/**
 * Marks record components required unless {@code @Nullable}, so generated TypeScript clients get
 * non-optional fields. springdoc only knows validation annotations, not jspecify.
 */
public class RecordNullability implements ModelConverter, OpenApiCustomizer {

    private final Map<String, Class<?>> records = new ConcurrentHashMap<>();

    @Override
    public @Nullable Schema resolve(AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
        var raw = rawClass(type.getType());
        if (raw != null && raw.isRecord()) {
            records.put(raw.getSimpleName(), raw);
        }
        return chain.hasNext() ? chain.next().resolve(type, context, chain) : null;
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public void customise(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        openApi.getComponents().getSchemas().forEach((name, schema) -> {
            var record = records.get(name);
            if (record == null || schema.getProperties() == null) {
                return;
            }
            var required = new ArrayList<String>();
            for (RecordComponent component : record.getRecordComponents()) {
                var property = (Schema) schema.getProperties().get(component.getName());
                if (property == null) {
                    continue;
                }
                if (isNullable(record, component)) {
                    schema.getProperties().put(component.getName(), nullable(property));
                } else {
                    required.add(component.getName());
                }
            }
            schema.setRequired(required.isEmpty() ? null : required);
        });
    }

    // Matches by simple name: the code base uses both jspecify's and Spring's @Nullable
    private static boolean isNullable(Class<?> record, RecordComponent component) {
        var annotated = new ArrayList<Annotation>(List.of(component.getAnnotatedType().getAnnotations()));
        annotated.addAll(List.of(component.getAnnotations()));
        annotated.addAll(List.of(component.getAccessor().getAnnotations()));
        try {
            annotated.addAll(List.of(record.getDeclaredField(component.getName()).getAnnotations()));
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("record without backing field: " + component, e);
        }
        return annotated.stream().anyMatch(a -> a.annotationType().getSimpleName().equals("Nullable"));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Schema nullable(Schema property) {
        if (property.get$ref() != null || property.getTypes() == null) {
            if (property.getOneOf() != null) {
                return property;
            }
            var wrapper = new Schema();
            wrapper.setOneOf(List.of(property, nullType()));
            return wrapper;
        }
        Set<String> types = new LinkedHashSet<>(property.getTypes());
        types.add("null");
        property.setTypes(types);
        return property;
    }

    @SuppressWarnings("rawtypes")
    private static Schema nullType() {
        var schema = new Schema();
        schema.setTypes(Set.of("null"));
        return schema;
    }

    private static @Nullable Class<?> rawClass(@Nullable Type type) {
        if (type instanceof Class<?> c) {
            return c;
        }
        if (type instanceof ParameterizedType p && p.getRawType() instanceof Class<?> c) {
            return c;
        }
        // generic arguments such as List<Node> arrive as Jackson JavaType
        if (type instanceof JavaType javaType) {
            return javaType.getRawClass();
        }
        return null;
    }
}
