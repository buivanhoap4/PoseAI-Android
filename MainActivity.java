package com.poseai.camera;
import android.Manifest;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.camera.core.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import android.hardware.camera2.CameraCharacteristics;
import androidx.core.content.ContextCompat;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.pose.*;
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions;
import java.util.concurrent.*;

public class MainActivity extends ComponentActivity {
 PreviewView preview; TextView status, guide; Camera camera; ImageCapture capture; ProcessCameraProvider provider;
 final ExecutorService worker=Executors.newSingleThreadExecutor();
 final PoseDetector detector=PoseDetection.getClient(new PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build());
 boolean front=false, auto=true; long lastFrame=0,lastEv=0,lastGuide=0; int stable=0, generation=0; boolean evBusy=false; String current="", candidate="", evStatus="Chờ camera"; double light=0;
 @Override public void onCreate(Bundle b){super.onCreate(b); getWindow().setFlags(1024,1024); LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(Color.rgb(12,18,16));root.setPadding(12,12,12,20);
 status=new TextView(this);status.setTextColor(0xffb8ef9e);status.setText("PoseAI 1.0 · "+Build.MANUFACTURER+" "+Build.MODEL);root.addView(status);
 preview=new PreviewView(this);preview.setScaleType(PreviewView.ScaleType.FIT_CENTER);root.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
 guide=new TextView(this);guide.setTextColor(Color.WHITE);guide.setTextSize(20);guide.setPadding(8,12,8,12);guide.setText("Hướng camera về người mẫu");root.addView(guide);
 LinearLayout row=new LinearLayout(this);root.addView(row);button(row,"Đổi cam",()->{front=!front;bind();});button(row,"CHỤP",()->shoot());button(row,"Thông số",()->details());
 LinearLayout row2=new LinearLayout(this);root.addView(row2);button(row2,"AI Auto bật/tắt",()->{auto=!auto;refresh();});button(row2,"Đổi hướng dẫn",()->{current="";candidate="";stable=0;lastGuide=0;});setContentView(root);
 if(checkSelfPermission(Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)start();else requestPermissions(new String[]{Manifest.permission.CAMERA},1); }
 void button(LinearLayout row,String label,Runnable r){Button b=new Button(this);b.setText(label);b.setAllCaps(false);row.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->r.run());}
 @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(g.length>0&&g[0]==PackageManager.PERMISSION_GRANTED)start();else guide.setText("Cần cấp quyền camera trong Cài đặt Android");}
 void start(){var f=ProcessCameraProvider.getInstance(this);f.addListener(()->{try{provider=f.get();bind();}catch(Exception e){guide.setText(e.toString());}},ContextCompat.getMainExecutor(this));}
 void bind(){if(provider==null)return;generation++;evBusy=false;try{provider.unbindAll();Preview p=new Preview.Builder().build();p.setSurfaceProvider(preview.getSurfaceProvider());capture=new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build();ImageAnalysis a=new ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build();a.setAnalyzer(worker,this::analyze);camera=provider.bindToLifecycle(this,front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA,p,capture,a);evStatus="Đã kết nối";refresh();}catch(Exception e){guide.setText("Lỗi camera: "+e.getMessage());}}
 @androidx.annotation.OptIn(markerClass=ExperimentalGetImage.class) void analyze(ImageProxy im){long now=SystemClock.elapsedRealtime();if(now-lastFrame<650||im.getImage()==null){im.close();return;}lastFrame=now;int gen=generation;var plane=im.getPlanes()[0];var buf=plane.getBuffer();long sum=0,n=0;for(int y=0;y<im.getHeight();y+=8)for(int x=0;x<im.getWidth();x+=8){int i=y*plane.getRowStride()+x*plane.getPixelStride();if(i<buf.limit()){sum+=buf.get(i)&255;n++;}}double mean=n==0?0:(double)sum/n;
 try{detector.process(InputImage.fromMediaImage(im.getImage(),im.getImageInfo().getRotationDegrees())).addOnSuccessListener(pose->{if(gen!=generation)return;light=mean;adjust();advise(pose);refresh();}).addOnFailureListener(e->guide.setText("AI: "+e.getMessage())).addOnCompleteListener(t->im.close());}catch(Exception e){im.close();}}
 void adjust(){if(!auto||camera==null||evBusy||SystemClock.elapsedRealtime()-lastEv<3500)return;var state=camera.getCameraInfo().getExposureState();if(!state.isExposureCompensationSupported()){evStatus="EV không hỗ trợ";return;}int old=state.getExposureCompensationIndex();int delta=light<75?1:light>185?-1:0;int next=Math.max(state.getExposureCompensationRange().getLower(),Math.min(state.getExposureCompensationRange().getUpper(),old+delta));if(next==old)return;lastEv=SystemClock.elapsedRealtime();evBusy=true;int gen=generation;var f=camera.getCameraControl().setExposureCompensationIndex(next);f.addListener(()->{if(gen!=generation)return;evBusy=false;try{int actual=f.get();evStatus="EV xác nhận: "+actual*state.getExposureCompensationStep().doubleValue();}catch(Exception e){evStatus="EV bị từ chối";}refresh();},ContextCompat.getMainExecutor(this));}
 PoseLandmark point(Pose p,int id){var x=p.getPoseLandmark(id);return x!=null&&x.getInFrameLikelihood()>.65?x:null;}
 void advise(Pose p){var l=point(p,PoseLandmark.LEFT_SHOULDER);var r=point(p,PoseLandmark.RIGHT_SHOULDER);var a=point(p,PoseLandmark.LEFT_ANKLE);var b=point(p,PoseLandmark.RIGHT_ANKLE);String s;if(l==null||r==null)s="Người chụp: hướng máy về người mẫu";else if(a==null||b==null)s="Người chụp: lùi lại nếu muốn chụp toàn thân";else {float width=Math.max(1,Math.abs(l.getPosition().x-r.getPosition().x));var w=point(p,PoseLandmark.LEFT_WRIST);var h=point(p,PoseLandmark.LEFT_HIP);if(Math.abs(a.getPosition().x-b.getPosition().x)<width*.35)s="Người mẫu: tách nhẹ hai chân";else if(w!=null&&h!=null&&Math.abs(w.getPosition().x-h.getPosition().x)<width*.18)s="Người mẫu: thử đưa một tay ra khỏi thân";else s="Giữ tư thế · sẵn sàng chụp";}if(!s.equals(candidate)){candidate=s;stable=1;}else stable++;long now=SystemClock.elapsedRealtime();if(stable>=3&&!s.equals(current)&&(current.isEmpty()||now-lastGuide>=8000)){current=s;lastGuide=now;guide.setText(s);}}
 void refresh(){status.setText("PoseAI · "+Build.MODEL+" · AI "+(auto?"AUTO":"EV OFF")+"\nSáng Y: "+Math.round(light)+"/255 · "+evStatus);}
 @androidx.annotation.OptIn(markerClass=androidx.camera.camera2.interop.ExperimentalCamera2Interop.class) void details(){if(camera==null)return;var info=camera.getCameraInfo();var c=Camera2CameraInfo.from(info);String s="Thiết bị: "+Build.MANUFACTURER+" "+Build.MODEL+"\nCamera ID: "+c.getCameraId()+"\nEV: "+info.getExposureState().getExposureCompensationRange()+"\nISO hỗ trợ: "+c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)+"\nThời gian phơi sáng (ns): "+c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)+"\nTiêu cự (mm): "+java.util.Arrays.toString(c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS))+"\nISO/tốc độ: chỉ đọc khả năng, chưa điều khiển. AF/AWB do camera tự xử lý.";new android.app.AlertDialog.Builder(this).setTitle("Phần cứng thực tế").setMessage(s).setPositiveButton("Đóng",null).show();}
 void shoot(){if(capture==null)return;ContentValues v=new ContentValues();v.put(MediaStore.Images.Media.DISPLAY_NAME,"PoseAI_"+System.currentTimeMillis()+".jpg");v.put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg");v.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/PoseAI");capture.takePicture(new ImageCapture.OutputFileOptions.Builder(getContentResolver(),MediaStore.Images.Media.EXTERNAL_CONTENT_URI,v).build(),ContextCompat.getMainExecutor(this),new ImageCapture.OnImageSavedCallback(){public void onImageSaved(ImageCapture.OutputFileResults r){Toast.makeText(MainActivity.this,"Đã lưu ảnh",Toast.LENGTH_SHORT).show();}public void onError(ImageCaptureException e){Toast.makeText(MainActivity.this,e.getMessage(),Toast.LENGTH_LONG).show();}});}
 @Override protected void onDestroy(){if(provider!=null)provider.unbindAll();detector.close();worker.shutdown();super.onDestroy();}
}
