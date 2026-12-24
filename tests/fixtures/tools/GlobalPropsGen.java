// Makes tests/fixtures/vision-global-props.data.bin: the Py3Fixture project's global-props (8.3 stores it as the serialized
// GlobalProps in data.bin) with the user source "default" for Vision client sign-in, written by Ignition's own GlobalProps.
//   javac -cp "<ignition>/lib/core/common/*" GlobalPropsGen.java && java -cp "<ignition>/lib/core/common/*:." GlobalPropsGen default vision-global-props.data.bin
import com.inductiveautomation.ignition.common.project.GlobalProps;
import com.inductiveautomation.ignition.common.resourcecollection.Resource;
import java.nio.file.*;
public class GlobalPropsGen {
  public static void main(String[] a) throws Exception {
    GlobalProps p = GlobalProps.newInstance();
    p.setAuthProfileName(a[0]);
    Resource r = p.toResource("Py3Fixture");
    Files.write(Path.of(a[1]), r.getData("data.bin").get().getBytes());
    System.out.println(r.getAttributes());
  }
}
