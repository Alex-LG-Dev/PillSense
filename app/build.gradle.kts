plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.google.services)
}

android {
    namespace = "com.equipo5.pillsense"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.equipo5.pillsense"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)

    // Splash screen (T031)
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.database)
    // Avisos al cuidador de tomas olvidadas (T071)
    implementation(libs.firebase.messaging)
    // Actualizar el widget con la App cerrada (T130)
    implementation(libs.work.runtime)
    // Leer el nombre del medicamento en la foto de la caja (T132)
    implementation("com.google.mlkit:text-recognition:16.0.1")

    // Inicio de sesión con Google
    implementation("com.google.firebase:firebase-auth")
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    // Inicio de sesion con Facebook
    implementation("com.facebook.android:facebook-login:17.0.0")

    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)

    implementation("com.github.bumptech.glide:glide:4.16.0")

    // Mapa de farmacias cercanas (Google Maps + GPS) (T119)
    implementation("com.google.android.gms:play-services-maps:19.0.0")
    implementation("com.google.android.gms:play-services-location:21.3.0")
}