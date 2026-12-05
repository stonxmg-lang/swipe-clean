package com.stonx.swipeclean

/** What a category shows. Built-in ones fill themselves; [Custom] holds what the user moved in. */
sealed class CategoryKey(val title: String) {
    data object All : CategoryKey("الكل")
    data object Favorites : CategoryKey("المفضلة")
    data object Videos : CategoryKey("الفيديوهات")
    data object Screenshots : CategoryKey("Screenshots")
    data object Camera : CategoryKey("Camera")
    data object Downloads : CategoryKey("التنزيلات")
    class Custom(val category: Category) : CategoryKey(category.name) {
        override fun equals(other: Any?) = other is Custom && other.category.id == category.id
        override fun hashCode() = category.id.hashCode()
    }

    companion object {
        // A getter, not a stored list: a stored one is built while CategoryKey itself is still
        // initializing (triggered by the first object used), so that object would be null in it.
        val builtIn: List<CategoryKey> get() = listOf(All, Favorites, Videos, Screenshots, Camera, Downloads)
    }
}
