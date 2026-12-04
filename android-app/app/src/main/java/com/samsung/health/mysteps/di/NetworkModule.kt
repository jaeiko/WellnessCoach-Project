package com.samsung.health.mysteps.di

import com.samsung.health.mysteps.data.api.ChatApiService
import com.samsung.health.mysteps.BuildConfig
import com.samsung.health.mysteps.data.UserIdentity
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    // ⚠️ 중요: localhost는 에뮬레이터에서 접근할 수 없으므로 10.0.2.2를 사용해야 합니다.
    private val BASE_URL = BuildConfig.WELLNESS_API_URL

    @Provides
    @Singleton
    fun provideRetrofit(identity: UserIdentity): Retrofit {
        return Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request().newBuilder()
                identity.consentVersion?.let { request.header("X-Wellness-Consent", it) }
                chain.proceed(request.build()).also { if (it.code == 428) identity.sharingAllowed = false }
            }.connectTimeout(10, TimeUnit.SECONDS).readTimeout(70, TimeUnit.SECONDS).callTimeout(75, TimeUnit.SECONDS).build())
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    @Provides
    @Singleton
    fun provideChatApiService(retrofit: Retrofit): ChatApiService {
        return retrofit.create(ChatApiService::class.java)
    }
}