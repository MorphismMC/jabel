plugins {
    java
}

group = providers.gradleProperty("jabel.group").get()
version = providers.gradleProperty("jabel.version").get()
