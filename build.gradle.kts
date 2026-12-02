plugins {
    id("jabel.java-library") apply false
}

group = providers.gradleProperty("jabel.group").get()
version = providers.gradleProperty("jabel.version").get()
