package de.audi.atip.utils.generics;

/** Compile-only stub for the stock interface in lsd.jxe. */
public interface GCopyOnWriteArrayList<T> {
    int size();

    GIterator<T> iterator();

    boolean addIfAbsent(T value);

    boolean remove(T value);

    void clear();
}
