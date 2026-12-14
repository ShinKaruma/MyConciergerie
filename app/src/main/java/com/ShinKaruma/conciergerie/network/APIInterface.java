package com.ShinKaruma.conciergerie.network;


import com.ShinKaruma.conciergerie.adders.AppartementCreateDTO;
import com.ShinKaruma.conciergerie.adders.LocationServiceRequest;
import com.ShinKaruma.conciergerie.adders.PrestationActionRequest;
import com.ShinKaruma.conciergerie.pojo.Appartement;
import com.ShinKaruma.conciergerie.pojo.CalendarEvent;
import com.ShinKaruma.conciergerie.pojo.CatalogService;
import com.ShinKaruma.conciergerie.pojo.LocationServiceSummary;
import com.ShinKaruma.conciergerie.pojo.LocationDetail;
import com.ShinKaruma.conciergerie.adders.LocationDates;
import com.ShinKaruma.conciergerie.adders.LocationCreateRequest;
import com.ShinKaruma.conciergerie.pojo.Concierge;
import com.ShinKaruma.conciergerie.pojo.PlanningDay;
import com.ShinKaruma.conciergerie.pojo.Proprietaire;
import com.ShinKaruma.conciergerie.pojo.ProfessionalContact;
import com.ShinKaruma.conciergerie.pojo.User;
import com.google.gson.JsonObject;

import java.util.List;

import okhttp3.RequestBody;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.Headers;
import retrofit2.http.Header;
import retrofit2.http.Url;
import retrofit2.http.PATCH;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;


public interface APIInterface {

    @POST
    Call<JsonObject> postOffline(@Url String path, @Header("Idempotency-Key") String key,
                                 @Header("X-Base-Revision") Integer revision, @Body RequestBody body);

    @PATCH
    Call<JsonObject> patchOffline(@Url String path, @Header("Idempotency-Key") String key,
                                  @Header("X-Base-Revision") int revision,
                                  @Header("X-Resolve-Conflict") Integer conflict, @Body RequestBody body);

    @DELETE
    Call<JsonObject> deleteOffline(@Url String path, @Header("Idempotency-Key") String key,
                                   @Header("X-Base-Revision") int revision);
    @GET
    Call<JsonObject> getOfflineTarget(@Url String relativePath);

    @GET("offline-conflicts")
    Call<JsonObject> getOfflineConflicts(@Query("after") int after);

    @POST("offline-conflicts/{id}/dismiss")
    Call<Void> dismissConflict(@Path("id") int id);

    @GET("me")
    Call<User> getMe();

    @GET("conciergerie/me")
    Call<com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Agency> getCurrentAgency();

    @GET("conciergerie/me/contacts")
    Call<com.ShinKaruma.conciergerie.pojo.AgencyDirectory.Page> getAgencyContacts(@Query("page") int page);

    @POST("proprietaires/{id}/invitation")
    Call<Void> inviteOwner(@Path("id") int id);

    @GET("me/professional-contact")
    Call<ProfessionalContact> getProfessionalContact();

    @PATCH("me/professional-contact")
    Call<ProfessionalContact> updateProfessionalContact(@Body JsonObject fields);

    @PATCH("me/profile")
    Call<User> updateProfile(@Body JsonObject fields);

    @POST("me/password")
    Call<Void> changePassword(@Body JsonObject passwords);

    @GET("proprietaires")
    Call<List<Proprietaire>> getProprietaires(
    );

    @GET("proprietaires")
    Call<List<Proprietaire>> getProprietairesByUserId(
            @Query("user") int idUser
    );

    @GET("concierges")
    Call<List<Concierge>> getConcierges(
    );

    @GET("concierge")
    Call<List<Concierge>> getConciergeByUserId(
            @Query("user") int idUser
    );

    @POST("appartements")
    Call<Void> createAppartement(
        @Body AppartementCreateDTO appartement
    );

    @GET("appartements")
    Call<List<Appartement>> getAppartementsPage(@Query("page") int page);

    @GET("proprietaires")
    Call<List<Proprietaire>> getProprietairesPage(@Query("page") int page);

    @GET("appartements/{idAppartement}")
    Call<Appartement> getAppartementById(
            @Path("idAppartement") int idAppartement
    );

    @Headers("Content-Type: application/merge-patch+json")
    @PATCH("appartements/{id}")
    Call<Appartement> updateAppartement(@Path("id") int id, @Body AppartementCreateDTO data);

    @DELETE("appartements/{id}")
    Call<Void> deleteAppartement(@Path("id") int id);

    @GET("services")
    Call<List<CatalogService>> getServices(@Query("page") int page);

    @GET("services/{id}")
    Call<CatalogService> getCatalogService(@Path("id") int id);

    @POST("services")
    Call<CatalogService> createCatalogService(@Body RequestBody body);

    @PATCH("services/{id}")
    Call<CatalogService> updateCatalogService(@Path("id") int id, @Body RequestBody body);

    @POST("location_services")
    Call<LocationServiceSummary> addLocationService(@Body LocationServiceRequest request);

    @POST("location_services/{id}/realiser")
    Call<LocationServiceSummary> completeLocationService(@Path("id") int id, @Body PrestationActionRequest data);

    @POST("location_services/{id}/annuler")
    Call<LocationServiceSummary> cancelLocationService(@Path("id") int id, @Body PrestationActionRequest data);

    @POST("locations")
    Call<LocationDetail> createLocation(@Body LocationCreateRequest location);

    @GET("locations/{id}")
    Call<LocationDetail> getLocation(@Path("id") int id);

    @Headers("Content-Type: application/merge-patch+json")
    @PATCH("locations/{id}")
    Call<LocationDetail> updateLocation(@Path("id") int id, @Body LocationDates dates);

    @DELETE("locations/{id}")
    Call<Void> deleteLocation(@Path("id") int id);

    @GET("planning")
    Call<List<PlanningDay>> getPlanning();

    @GET("calendar")
    Call<List<CalendarEvent>> getCalendar(
            @Query("from") String from,
            @Query("to") String to
            );






}
