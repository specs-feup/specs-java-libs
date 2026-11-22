/**
 * Copyright 2020 SPeCS.
 * 
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 * 
 * http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package pt.up.fe.specs.util.utilities;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Maps classes to other assignable classes that have been added to this
 * instance, respecting the hierarchy and the order by which classes where
 * added.
 * 
 * @author jbispo
 *
 */
public class ClassMapper {

    private final Set<Class<?>> currentClasses;
    private final Map<Class<?>, Optional<Class<?>>> mappings;

    public ClassMapper() {
        currentClasses = new LinkedHashSet<>();
        mappings = new ConcurrentHashMap<>();
    }

    public ClassMapper(ClassMapper classMapper) {
        synchronized (classMapper) {
            currentClasses = new LinkedHashSet<>(classMapper.currentClasses);
            mappings = new ConcurrentHashMap<>(classMapper.mappings);
        }
    }

    public synchronized boolean add(Class<?> aClass) {
        if (aClass == null) {
            throw new IllegalArgumentException("Class cannot be null");
        }

        boolean added = currentClasses.add(aClass);
        if (added) {
            mappings.clear();
        }
        return added;
    }

    public Optional<Class<?>> map(Class<?> aClass) {
        if (aClass == null) {
            throw new IllegalArgumentException("Class cannot be null");
        }

        var cached = mappings.get(aClass);
        if (cached != null) {
            return cached;
        }

        // Coordinate cold lookups with registration so an old result cannot
        // be inserted after add() clears the cache.
        synchronized (this) {
            return mappings.computeIfAbsent(aClass, key -> Optional.ofNullable(calculateMapping(key)));
        }
    }

    private Class<?> calculateMapping(Class<?> aClass) {
        /// Check if class is exactly one of the classes already present
        if (currentClasses.contains(aClass)) {
            return aClass;
        }

        Class<?> currentClass = aClass;

        while (currentClass != null) {
            // Test current class
            if (this.currentClasses.contains(currentClass)) {
                return currentClass;
            }

            // Test interfaces recursively
            Class<?> interfaceMapping = findInterfaceMapping(currentClass);
            if (interfaceMapping != null) {
                return interfaceMapping;
            }

            // Go to the next super class
            currentClass = currentClass.getSuperclass();
        }

        return null;
    }

    private Class<?> findInterfaceMapping(Class<?> aClass) {
        // Check interfaces of this class
        for (Class<?> interf : aClass.getInterfaces()) {
            if (this.currentClasses.contains(interf)) {
                return interf;
            }
            // Recursively check interfaces of interfaces
            Class<?> nestedInterfaceMapping = findInterfaceMapping(interf);
            if (nestedInterfaceMapping != null) {
                return nestedInterfaceMapping;
            }
        }
        return null;
    }

}
