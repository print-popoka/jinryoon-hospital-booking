package com.example.hospitalbooking;
import android.content.Intent;
import android.os.Bundle;
import com.example.hospitalbooking.data.model.Reservation;
import com.example.hospitalbooking.ui.Formats;
public class BookingCompleteActivity extends ServiceActivity {
 @Override protected void onCreate(Bundle state) { super.onCreate(state); page(R.id.booking_complete_root,"예약 안내");
 long id=getIntent().getLongExtra(EXTRA_RESERVATION_ID,0); Reservation r=store().findById(id);
 if(r==null){error("예약 내용을 확인할 수 없습니다.");button(R.id.receipt_home,"홈으로",()->open(HomeActivity.class),true);return;}
 heading(getIntent().getBooleanExtra("changed",false)?"예약을 변경했어요":"예약이 완료됐어요");
 text("예약번호 JN-"+String.format(java.util.Locale.ROOT,"%06d",id),16,false);
 section(r.hospitalName(),Formats.dateTime(r.date(),r.time())+"\n"+r.doctorName()+" 의사 · "+r.departmentName());
 section("방문 전 확인해 주세요","가상 예약이며 실제 의료기관에 접수되지 않습니다.\n예약 변경과 취소는 내 예약에서 확인할 수 있어요.");
 button(R.id.receipt_detail,"이 예약 상세 보기",()->{
 Intent home=new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
 startActivities(new Intent[]{home,new Intent(this,MyReservationsActivity.class),new Intent(this,ReservationDetailActivity.class).putExtra(EXTRA_RESERVATION_ID,id)});finish();},false);
 button(R.id.receipt_home,"홈으로",()->{startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish();},false);
 button(R.id.receipt_reservations,"내 예약 보기",()->{goToMyReservationsAfterConfirm();finish();},true);
 }
}
