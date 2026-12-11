package com.ShinKaruma.conciergerie.network;

import com.ShinKaruma.conciergerie.pojo.Proprietaire;
import com.google.gson.JsonObject;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.POST;
import retrofit2.http.Path;

public interface AuthApi {

    @POST("account-links/{purpose}")
    Call<Void> requestLink(@Path("purpose") String purpose, @Body JsonObject request);

    @POST("login_check")
    Call<TokenPair> login(@Body LoginRequest login);

    @POST("token/refresh")
    Call<TokenPair> refresh(@Body RefreshRequest request);

    @POST("register")
    Call<ConciergeRegister> registerConcierge(@Body ConciergeRegister user);

    @POST("register")
    Call<ProprietaireRegister> registerProprietaire(@Body ProprietaireRegister user);


}
