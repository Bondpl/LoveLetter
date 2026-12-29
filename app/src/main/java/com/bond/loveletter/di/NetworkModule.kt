package com.bond.loveletter.di

import android.content.Context
import com.bond.loveletter.data.network.LoveLetterApiService
import com.bond.loveletter.data.network.NetworkClient
import com.bond.loveletter.data.repository.AuthRepository
import com.bond.loveletter.data.repository.DrawingRepository
import com.bond.loveletter.data.repository.MonetizationRepository
import com.bond.loveletter.data.storage.SessionManager
import com.bond.loveletter.monetization.BillingManager
import com.bond.loveletter.monetization.RewardedAdManager

object NetworkModule {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var authRepository: AuthRepository? = null

    @Volatile
    private var drawingRepository: DrawingRepository? = null

    @Volatile
    private var monetizationRepository: MonetizationRepository? = null

    @Volatile
    private var rewardedAdManager: RewardedAdManager? = null

    @Volatile
    private var billingManager: BillingManager? = null

    fun initialize(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
    }

    private fun getContext(context: Context? = null): Context {
        return context?.applicationContext
            ?: appContext
            ?: throw IllegalStateException("NetworkModule not initialized with Context")
    }

    fun getSessionManager(context: Context? = null): SessionManager {
        return SessionManager.getInstance(getContext(context))
    }

    fun getApiService(context: Context? = null): LoveLetterApiService {
        return NetworkClient.getApiService(getContext(context))
    }

    fun getMonetizationRepository(context: Context? = null): MonetizationRepository {
        return monetizationRepository ?: synchronized(this) {
            monetizationRepository ?: run {
                val ctx = getContext(context)
                MonetizationRepository(getApiService(ctx), getSessionManager(ctx)).also {
                    monetizationRepository = it
                }
            }
        }
    }

    fun getRewardedAdManager(context: Context? = null): RewardedAdManager {
        return rewardedAdManager ?: synchronized(this) {
            rewardedAdManager ?: run {
                val ctx = getContext(context)
                RewardedAdManager(ctx).also { rewardedAdManager = it }
            }
        }
    }

    fun getBillingManager(context: Context? = null): BillingManager {
        return billingManager ?: synchronized(this) {
            billingManager ?: run {
                val ctx = getContext(context)
                BillingManager(ctx, getMonetizationRepository(ctx)).also { billingManager = it }
            }
        }
    }

    fun getAuthRepository(context: Context? = null): AuthRepository {
        return authRepository ?: synchronized(this) {
            authRepository ?: run {
                val ctx = getContext(context)
                AuthRepository(
                    getApiService(ctx),
                    getSessionManager(ctx),
                    getMonetizationRepository(ctx)
                ).also { authRepository = it }
            }
        }
    }

    fun getDrawingRepository(context: Context? = null): DrawingRepository {
        return drawingRepository ?: synchronized(this) {
            drawingRepository ?: run {
                val ctx = getContext(context)
                DrawingRepository(
                    getApiService(ctx),
                    getSessionManager(ctx),
                    getMonetizationRepository(ctx)
                ).also { drawingRepository = it }
            }
        }
    }
}
