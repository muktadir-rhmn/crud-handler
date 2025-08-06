package dev.muktadir.crudhandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.criteria.*;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public abstract class CRUDController<Entity, IDType> {
    /**
     Entity must have getters or setters. Otherwise, ObjectMapper does fill out the fields.
     */

    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private EntityManager entityManager;

    private final Class<Entity> entityClass;

    public CRUDController() {
        this.entityClass = getGenericTypeClass();
    }

    @GetMapping
    public ResponseEntity<List<Entity>> get(
            @RequestParam Map<String, Object> filters,
            @RequestParam(defaultValue = "0") int pageNo,
            @RequestParam(defaultValue = "100") int size,
            @RequestParam(required = false) String sortBy,
            @RequestParam(required = false) String sortDir
    ) {
        filters.remove("pageNo");
        filters.remove("size");
        filters.remove("sortBy");
        filters.remove("sortDir");

        CriteriaBuilder cb = entityManager.getCriteriaBuilder();
        CriteriaQuery<Entity> query = cb.createQuery(entityClass);
        Root<Entity> root = query.from(entityClass);

        List<Predicate> predicates = new ArrayList<>();
        try {
            for (Map.Entry<String, Object> entry : filters.entrySet()) {
                if (entry.getValue() != null) {
                    predicates.add(cb.equal(root.get(entry.getKey()), entry.getValue()));
                }
            }

            if (sortBy != null) {
                Path<Object> path = root.get(sortBy);
                if (sortDir != null) {
                    query.orderBy("desc".equalsIgnoreCase(sortDir) ? cb.desc(path) : cb.asc(path));
                } else {
                    query.orderBy(cb.asc(path));
                }
            }
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().build();
        }

        query.where(cb.and(predicates.toArray(new Predicate[0])));

        List<Entity> entities = entityManager
                .createQuery(query)
                .setFirstResult(pageNo * size)
                .setMaxResults(size)
                .getResultList();
        return ResponseEntity.ok(entities);
    }

    @GetMapping("/{id}")
    public ResponseEntity<Entity> getOne(@PathVariable IDType id) {
        Entity entity = entityManager.find(entityClass, id);
        if (entity == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(entity);
    }


    @PostMapping
    @Transactional
    public ResponseEntity<?> create(@RequestBody Map<String, Object> entityMap) {
        try {
            Entity entity = objectMapper.convertValue(entityMap, entityClass);
            entityManager.persist(entity);
            return ResponseEntity.ok(entity);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid entity structure"));
        }
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable IDType id) {
        Entity entity = entityManager.find(entityClass, id);
        if (entity == null) {
            return ResponseEntity.notFound().build();
        }
        entityManager.remove(entity);
        return ResponseEntity.noContent().build();
    }


    /**
     * @param entityMap must contain the ID of the entity
     */
    @PutMapping
    @Transactional
    public ResponseEntity<Entity> update(@RequestBody Map<String, Object> entityMap) {
        try {
            Entity entity = objectMapper.convertValue(entityMap, entityClass);
            entityManager.merge(entity);
            return ResponseEntity.ok(entity);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    private Class<Entity> getGenericTypeClass() {
        Type type = getClass().getGenericSuperclass();
        if (type instanceof ParameterizedType parameterizedType) {
            return (Class<Entity>) parameterizedType.getActualTypeArguments()[0];
        }
        throw new IllegalStateException("Unable to determine generic type");
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, String>> handleConstraintViolationException(ConstraintViolationException ex) {
        Map<String, String> errors = new HashMap<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            String fieldName = violation.getPropertyPath().toString();
            String errorMessage = violation.getMessage();
            errors.put(fieldName, errorMessage);
        }
        return new ResponseEntity<>(errors, HttpStatus.BAD_REQUEST);
    }

}
